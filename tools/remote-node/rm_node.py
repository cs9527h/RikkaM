#!/usr/bin/env python3
"""Rikkahub-M 远程长期任务节点（RM3-089）。

这是一个可以放在用户自己服务器上的最小常在线执行器：
- 手机用 HTTPS + Bearer token 提交 job，PUT 幂等，断线重试不会重复跑；
- 节点把 job 落到 SQLite，进程重启后继续执行；
- 手机轮询状态，取消会设置 cancel_requested，执行器在下一个检查点终止；
- 凭据撤销后所有请求 401，运行中的 job 被取消。

依赖只有 Python 3.9+ 标准库。模型调用走任意 OpenAI 兼容 /chat/completions。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sqlite3
import threading
import time
import urllib.error
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Callable, Optional

MAX_BODY = 256 * 1024
MAX_RESULT = 100_000
TERMINAL = {"SUCCEEDED", "FAILED", "CANCELLED", "EXPIRED"}


def now_ms() -> int:
    return int(time.time() * 1000)


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


class JobExecutor:
    """默认执行器：OpenAI 兼容接口。测试可注入假执行器。"""

    def __init__(self, base_url: str, api_key: str, model: str, timeout: int = 900):
        self.base_url = base_url.rstrip("/")
        self.api_key = api_key
        self.model = model
        self.timeout = timeout

    def __call__(self, prompt: str, should_stop: Callable[[], bool]) -> str:
        if not self.base_url or not self.model:
            raise RuntimeError("节点未配置执行器（--llm-base / --model）")
        payload = json.dumps({
            "model": self.model,
            "messages": [{"role": "user", "content": prompt}],
            "stream": False,
        }).encode("utf-8")
        request = urllib.request.Request(
            self.base_url + "/chat/completions",
            data=payload,
            headers={
                "Content-Type": "application/json",
                "Authorization": "Bearer " + self.api_key,
            },
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=self.timeout) as response:
            body = json.loads(response.read(MAX_BODY).decode("utf-8"))
        content = body["choices"][0]["message"]["content"]
        if not isinstance(content, str) or not content.strip():
            raise RuntimeError("模型返回空内容")
        return content[:MAX_RESULT]


class NodeStore:
    def __init__(self, root: str):
        os.makedirs(root, exist_ok=True)
        self.path = os.path.join(root, "node.db")
        self.lock = threading.RLock()
        self.conn = sqlite3.connect(self.path, check_same_thread=False)
        self.conn.row_factory = sqlite3.Row
        with self.lock:
            self.conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                CREATE TABLE IF NOT EXISTS jobs (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    prompt TEXT NOT NULL,
                    deadline_at INTEGER NOT NULL,
                    idempotency_key TEXT NOT NULL,
                    state TEXT NOT NULL,
                    progress INTEGER NOT NULL DEFAULT 0,
                    result TEXT,
                    error TEXT,
                    cancel_requested INTEGER NOT NULL DEFAULT 0,
                    attempts INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    started_at INTEGER,
                    finished_at INTEGER
                );
                """
            )
            self.conn.commit()

    def meta(self, key: str) -> Optional[str]:
        with self.lock:
            row = self.conn.execute("SELECT value FROM meta WHERE key=?", (key,)).fetchone()
            return row["value"] if row else None

    def set_meta(self, key: str, value: str) -> None:
        with self.lock:
            self.conn.execute(
                "INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                (key, value),
            )
            self.conn.commit()

    def create_job(self, job: dict) -> tuple[dict, bool]:
        with self.lock:
            row = self.conn.execute("SELECT * FROM jobs WHERE id=?", (job["id"],)).fetchone()
            if row:
                if row["idempotency_key"] != job["idempotencyKey"]:
                    raise ValueError("job id 已被不同的幂等键占用")
                return dict(row), False
            ts = now_ms()
            self.conn.execute(
                """INSERT INTO jobs(id,title,prompt,deadline_at,idempotency_key,state,progress,
                   created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)""",
                (job["id"], job["title"], job["prompt"], job["deadlineAt"], job["idempotencyKey"],
                 "QUEUED", 0, ts, ts),
            )
            self.conn.commit()
            return dict(self.conn.execute("SELECT * FROM jobs WHERE id=?", (job["id"],)).fetchone()), True

    def job(self, job_id: str) -> Optional[dict]:
        with self.lock:
            row = self.conn.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
            return dict(row) if row else None

    def pending(self) -> list[dict]:
        with self.lock:
            rows = self.conn.execute(
                "SELECT * FROM jobs WHERE state IN ('QUEUED','RUNNING') ORDER BY created_at"
            ).fetchall()
            return [dict(row) for row in rows]

    def update(self, job_id: str, **fields) -> None:
        if not fields:
            return
        fields["updated_at"] = now_ms()
        columns = ", ".join(f"{key}=?" for key in fields)
        with self.lock:
            self.conn.execute(f"UPDATE jobs SET {columns} WHERE id=?", (*fields.values(), job_id))
            self.conn.commit()

    def cancel(self, job_id: str) -> Optional[dict]:
        with self.lock:
            row = self.conn.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
            if not row:
                return None
            if row["state"] not in TERMINAL:
                self.conn.execute(
                    "UPDATE jobs SET cancel_requested=1,state='CANCELLED',finished_at=?,updated_at=? WHERE id=?",
                    (now_ms(), now_ms(), job_id),
                )
                self.conn.commit()
            return dict(self.conn.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone())

    def cancel_all_active(self, reason: str) -> None:
        with self.lock:
            self.conn.execute(
                "UPDATE jobs SET cancel_requested=1,state='CANCELLED',error=?,finished_at=?,updated_at=? "
                "WHERE state IN ('QUEUED','RUNNING')",
                (reason, now_ms(), now_ms()),
            )
            self.conn.commit()


class NodeService:
    def __init__(self, store: NodeStore, executor: Callable, max_workers: int = 2):
        self.store = store
        self.executor = executor
        self.lock = threading.RLock()
        self.running: dict[str, threading.Thread] = {}
        self.stopping = threading.Event()
        self.slots = threading.Semaphore(max_workers)

    def start(self) -> None:
        thread = threading.Thread(target=self._loop, name="node-scheduler", daemon=True)
        thread.start()

    def stop(self) -> None:
        self.stopping.set()

    def _loop(self) -> None:
        while not self.stopping.is_set():
            for job in self.store.pending():
                if job["cancel_requested"]:
                    self.store.update(job["id"], state="CANCELLED", finished_at=now_ms())
                    continue
                if now_ms() >= job["deadline_at"]:
                    self.store.update(
                        job["id"], state="EXPIRED", error="超过 deadline", cancel_requested=1,
                        finished_at=now_ms(),
                    )
                    continue
                with self.lock:
                    if job["id"] in self.running:
                        continue
                    self.running[job["id"]] = threading.Thread(
                        target=self._run_job, args=(job["id"],), daemon=True
                    )
                    self.running[job["id"]].start()
            time.sleep(1.0)

    def _should_stop(self, job_id: str) -> bool:
        row = self.store.job(job_id)
        return row is None or bool(row["cancel_requested"]) or row["state"] in TERMINAL

    def _run_job(self, job_id: str) -> None:
        try:
            with self.slots:
                job = self.store.job(job_id)
                if not job or job["state"] in TERMINAL:
                    return
                self.store.update(job_id, state="RUNNING", started_at=now_ms(), progress=5, attempts=job["attempts"] + 1)
                if self._should_stop(job_id):
                    return
                self.store.update(job_id, progress=20)
                try:
                    result = self.executor(job["prompt"], lambda: self._should_stop(job_id))
                except Exception as error:  # noqa: BLE001 - 节点必须把任意执行错误落库
                    if self._should_stop(job_id):
                        return
                    self.store.update(job_id, state="FAILED", error=str(error)[:500], finished_at=now_ms())
                    return
                if self._should_stop(job_id):
                    return
                self.store.update(
                    job_id, state="SUCCEEDED", progress=100,
                    result=(result or "")[:MAX_RESULT], finished_at=now_ms(),
                )
        finally:
            with self.lock:
                self.running.pop(job_id, None)

    def submit(self, job: dict) -> tuple[dict, bool]:
        return self.store.create_job(job)

    def status(self, job_id: str) -> Optional[dict]:
        job = self.store.job(job_id)
        if job and job["state"] in ("QUEUED", "RUNNING") and now_ms() >= job["deadline_at"]:
            self.store.update(job_id, state="EXPIRED", error="超过 deadline", cancel_requested=1, finished_at=now_ms())
            job = self.store.job(job_id)
        return job


def public_status(job: dict) -> dict:
    return {
        "jobId": job["id"],
        "state": job["state"],
        "progress": job.get("progress", 0),
        "result": job.get("result"),
        "error": job.get("error"),
        "updatedAt": job.get("updated_at", 0),
        "startedAt": job.get("started_at"),
        "finishedAt": job.get("finished_at"),
    }


def make_handler(service: NodeService, expected_hash: str):
    class Handler(BaseHTTPRequestHandler):
        server_version = "RikkahubNode/1"

        def log_message(self, fmt, *args):  # noqa: N802 - 标准库签名
            # 只记方法/路径，不记 Authorization 或请求体。
            print("%s - %s" % (self.address_string(), fmt % args))

        def _auth(self) -> bool:
            if service.store.meta("revoked") == "1":
                self._json(401, {"error": "credential revoked"})
                return False
            header = self.headers.get("Authorization", "")
            if not header.startswith("Bearer "):
                self._json(401, {"error": "missing bearer token"})
                return False
            if token_hash(header[7:].strip()) != expected_hash:
                self._json(401, {"error": "invalid token"})
                return False
            return True

        def _json(self, code: int, payload: dict) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _read(self) -> Optional[dict]:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0 or length > MAX_BODY:
                self._json(413 if length > MAX_BODY else 400, {"error": "invalid body size"})
                return None
            try:
                return json.loads(self.rfile.read(length).decode("utf-8"))
            except Exception:
                self._json(400, {"error": "invalid json"})
                return None

        def do_GET(self):  # noqa: N802
            if self.path == "/healthz":
                self._json(200, {"ok": True})
                return
            if not self._auth():
                return
            parts = self.path.strip("/").split("/")
            if len(parts) == 3 and parts[0] == "v1" and parts[1] == "jobs":
                job = service.status(parts[2])
                if not job:
                    self._json(404, {"error": "job not found"})
                    return
                self._json(200, public_status(job))
                return
            self._json(404, {"error": "not found"})

        def do_PUT(self):  # noqa: N802
            if not self._auth():
                return
            parts = self.path.strip("/").split("/")
            if len(parts) != 3 or parts[0] != "v1" or parts[1] != "jobs":
                self._json(404, {"error": "not found"})
                return
            body = self._read()
            if body is None:
                return
            job_id = parts[2]
            required = ("title", "prompt", "deadlineAt", "idempotencyKey")
            if any(not body.get(key) for key in required):
                self._json(400, {"error": "missing fields"})
                return
            if body["idempotencyKey"] != self.headers.get("Idempotency-Key", body["idempotencyKey"]):
                self._json(400, {"error": "idempotency key mismatch"})
                return
            try:
                job, created = service.submit({
                    "id": job_id,
                    "title": str(body["title"])[:200],
                    "prompt": str(body["prompt"])[:20_000],
                    "deadlineAt": int(body["deadlineAt"]),
                    "idempotencyKey": str(body["idempotencyKey"])[:200],
                })
            except ValueError as error:
                self._json(409, {"error": str(error)})
                return
            self._json(200 if created else 200, public_status(job))

        def do_POST(self):  # noqa: N802
            if self.path == "/v1/revoke":
                if not self._auth():
                    return
                service.store.set_meta("revoked", "1")
                service.store.cancel_all_active("节点凭据已撤销")
                self._json(200, {"ok": True})
                return
            if not self._auth():
                return
            parts = self.path.strip("/").split("/")
            if len(parts) == 4 and parts[0] == "v1" and parts[1] == "jobs" and parts[3] == "cancel":
                job = service.store.cancel(parts[2])
                if not job:
                    self._json(404, {"error": "job not found"})
                    return
                self._json(200, public_status(job))
                return
            self._json(404, {"error": "not found"})

    return Handler


def serve(service: NodeService, port: int, expected_hash: str, host: str = "0.0.0.0"):
    server = ThreadingHTTPServer((host, port), make_handler(service, expected_hash))
    server.daemon_threads = True
    return server


def main() -> None:
    parser = argparse.ArgumentParser(description="Rikkahub-M remote long-task node")
    parser.add_argument("--state", default="./rm-node-data")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--token", default=os.environ.get("RM_NODE_TOKEN", ""))
    parser.add_argument("--rotate-token", action="store_true")
    parser.add_argument("--llm-base", default=os.environ.get("RM_NODE_LLM_BASE", ""))
    parser.add_argument("--llm-key", default=os.environ.get("RM_NODE_LLM_KEY", ""))
    parser.add_argument("--model", default=os.environ.get("RM_NODE_MODEL", ""))
    args = parser.parse_args()

    store = NodeStore(args.state)
    configured = store.meta("token_hash")
    if not args.token:
        if not configured:
            raise SystemExit("首次启动必须通过 --token 或 RM_NODE_TOKEN 设置令牌")
        expected = configured
    else:
        if len(args.token) < 16:
            raise SystemExit("令牌至少 16 个字符")
        expected = token_hash(args.token)
        if configured and configured != expected and not args.rotate_token:
            raise SystemExit("令牌与已保存的不一致；确认轮换请加 --rotate-token")
        store.set_meta("token_hash", expected)
        store.set_meta("revoked", "0")
    store.set_meta("token_id", "tok-" + uuid.uuid4().hex[:8])

    executor = JobExecutor(args.llm_base, args.llm_key, args.model)
    service = NodeService(store, executor)
    service.start()
    server = serve(service, args.port, expected, args.host)
    print(f"Rikkahub node listening on {args.host}:{args.port}, state={args.state}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        service.stop()
        server.server_close()


if __name__ == "__main__":
    main()