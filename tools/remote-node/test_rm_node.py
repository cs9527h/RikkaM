#!/usr/bin/env python3
"""RM3-089 节点协议的行为测试：真实 SQLite + 真实 HTTP，执行器用可控假实现。"""
import json
import os
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
import rm_node  # noqa: E402

TOKEN = "test-token-0123456789abcdef"


class FakeExecutor:
    def __init__(self, delay=0.05, fail=False):
        self.delay = delay
        self.fail = fail
        self.calls = []
        self.started = threading.Event()

    def __call__(self, prompt, should_stop):
        self.calls.append(prompt)
        self.started.set()
        time.sleep(self.delay)
        if self.fail:
            raise RuntimeError("model exploded")
        return "结果：" + prompt


class NodeProtocolTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.store = rm_node.NodeStore(self.dir.name)
        self.executor = FakeExecutor()
        self.service = rm_node.NodeService(self.store, self.executor)
        self.service.start()
        self.server = rm_node.serve(self.service, 0, rm_node.token_hash(TOKEN), "127.0.0.1")
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.port}"

    def tearDown(self):
        self.service.stop()
        self.server.shutdown()
        self.server.server_close()
        self.dir.cleanup()

    def request(self, method, path, body=None, token=TOKEN, headers=None):
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(self.base + path, data=data, method=method)
        req.add_header("Content-Type", "application/json")
        if token:
            req.add_header("Authorization", "Bearer " + token)
        for key, value in (headers or {}).items():
            req.add_header(key, value)
        try:
            with urllib.request.urlopen(req, timeout=5) as response:
                return response.status, json.loads(response.read())
        except urllib.error.HTTPError as error:
            return error.code, json.loads(error.read())

    def job(self, job_id="job-1", deadline=None):
        return {
            "title": "长任务",
            "prompt": "写一份报告",
            "deadlineAt": deadline or rm_node.now_ms() + 60_000,
            "idempotencyKey": "idem-" + job_id,
            "_job": job_id,
        }

    def submit(self, job):
        body = dict(job)
        job_id = body.pop("_job")
        return self.request("PUT", f"/v1/jobs/{job_id}", body, headers={"Idempotency-Key": body["idempotencyKey"]})

    def wait_state(self, job_id, states, timeout=5):
        deadline = time.time() + timeout
        while time.time() < deadline:
            code, body = self.request("GET", f"/v1/jobs/{job_id}")
            if code == 200 and body["state"] in states:
                return body
            time.sleep(0.05)
        self.fail(f"job {job_id} did not reach {states}")

    def test_submit_poll_and_execute(self):
        code, body = self.submit(self.job())
        self.assertEqual(200, code)
        self.assertIn(body["state"], ("QUEUED", "RUNNING"))
        done = self.wait_state("job-1", ("SUCCEEDED",))
        self.assertEqual("结果：写一份报告", done["result"])
        self.assertEqual(100, done["progress"])

    def test_idempotent_resubmit_does_not_run_twice(self):
        job = self.job()
        self.assertEqual(200, self.submit(job)[0])
        self.wait_state("job-1", ("SUCCEEDED",))
        code, body = self.submit(job)
        self.assertEqual(200, code)
        self.assertEqual("SUCCEEDED", body["state"])
        self.assertEqual(1, len(self.executor.calls))

    def test_different_idempotency_key_is_conflict(self):
        self.submit(self.job())
        code, _ = self.request(
            "PUT", "/v1/jobs/job-1",
            {"title": "x", "prompt": "y", "deadlineAt": rm_node.now_ms() + 1000, "idempotencyKey": "other"},
            headers={"Idempotency-Key": "other"},
        )
        self.assertEqual(409, code)

    def test_auth_required_and_wrong_token_rejected(self):
        self.assertEqual(401, self.request("GET", "/v1/jobs/none", token="")[0])
        self.assertEqual(401, self.request("GET", "/v1/jobs/none", token="wrong-token-1234567890")[0])

    def test_cancel_stops_running_job(self):
        slow = FakeExecutor(delay=2)
        self.service.executor = slow
        self.submit(self.job())
        self.assertTrue(slow.started.wait(2))
        code, body = self.request("POST", "/v1/jobs/job-1/cancel")
        self.assertEqual(200, code)
        self.assertEqual("CANCELLED", body["state"])
        time.sleep(2.2)
        # 执行器即使返回，也不能把已取消的 job 改成成功。
        code, body = self.request("GET", "/v1/jobs/job-1")
        self.assertEqual("CANCELLED", body["state"])
        self.assertIsNone(body["result"])

    def test_deadline_expires_without_executor(self):
        self.submit(self.job(deadline=rm_node.now_ms() - 1))
        body = self.wait_state("job-1", ("EXPIRED",))
        self.assertIn("deadline", body["error"])

    def test_revoke_invalidates_token_and_cancels(self):
        self.submit(self.job())
        code, _ = self.request("POST", "/v1/revoke")
        self.assertEqual(200, code)
        self.assertEqual(401, self.request("GET", "/v1/jobs/job-1")[0])
        self.assertEqual("1", self.store.meta("revoked"))
        self.assertEqual("CANCELLED", self.store.job("job-1")["state"])

    def test_executor_failure_is_terminal(self):
        self.service.executor = FakeExecutor(fail=True)
        self.submit(self.job())
        body = self.wait_state("job-1", ("FAILED",))
        self.assertIn("model exploded", body["error"])


if __name__ == "__main__":
    unittest.main()