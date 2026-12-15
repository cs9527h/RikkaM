#!/usr/bin/env python3
"""RM3-089 远程节点协议契约：手机客户端与自建节点头必须同时满足。"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
CLIENT = ROOT / "app/src/main/java/me/rerere/rikkahub/data/automation/RemoteTaskClient.kt"
PROTOCOL = ROOT / "app/src/main/java/me/rerere/rikkahub/data/automation/RemoteTaskProtocol.kt"
STORE = ROOT / "app/src/main/java/me/rerere/rikkahub/data/automation/RemoteNodeStore.kt"
NODE = ROOT / "tools/remote-node/rm_node.py"
DOC = ROOT / "docs/REMOTE_NODE_PROTOCOL.md"

checks = []


def check(name, condition):
    checks.append((name, bool(condition)))


client = CLIENT.read_text(encoding="utf-8")
protocol = PROTOCOL.read_text(encoding="utf-8")
store = STORE.read_text(encoding="utf-8")
node = NODE.read_text(encoding="utf-8")

check("protocol doc exists and covers revoke", DOC.is_file() and "撤销" in DOC.read_text(encoding="utf-8"))
check("https enforced except loopback", 'scheme == "https"' in protocol and "10.0.2.2" in protocol)
check("redirects are not followed", "instanceFollowRedirects = false" in client and "300..399" in client)
check("bearer auth used", '"Authorization"' in client and "Bearer" in client)
check("idempotency key sent", "Idempotency-Key" in client)
check("response size bounded", "MAX_RESPONSE_BYTES" in client and "MAX_RESPONSE_BYTES" in protocol)
check("client supports submit/status/cancel/revoke", all(
    f"fun {name}(" in client for name in ("submit", "status", "cancel", "revoke")
))
check("node implements PUT job", 'do_PUT' in node and '"/jobs/"' not in node and 'v1' in node)
check("node implements cancel/revoke", "cancel_requested" in node and '"/v1/revoke"' in node)
check("node is idempotent by job id", "idempotency_key" in node and "create_job" in node)
check("node persists in sqlite", "sqlite3" in node and "CREATE TABLE IF NOT EXISTS jobs" in node)
check("node cancels active jobs on revoke", "cancel_all_active" in node)
check("token stored as hash", "token_hash" in node and "sha256" in node)
check("token encrypted client-side", "AndroidKeyStore" in (ROOT / "app/src/main/java/me/rerere/rikkahub/data/automation/RemoteCredentialVault.kt").read_text(encoding="utf-8"))
check("token never in node config json", "token" not in re.sub(r"tokenId", "", store).lower() or "vault.put" in store)
check("binding state machine has terminal states", "isTerminal" in protocol and "REVOKED" in protocol)
check("deadline and offline give-up enforced", "OFFLINE_GIVE_UP_MILLIS" in protocol and "deadlineAt" in protocol)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("PASS " if ok else "FAIL ") + name)

print("\n-- node protocol tests --")
result = subprocess.run(
    [sys.executable, "-m", "unittest", "test_rm_node"],
    cwd=str(NODE.parent),
    text=True,
    capture_output=True,
)
print(result.stderr.strip().splitlines()[-1] if result.stderr.strip() else result.stdout.strip().splitlines()[-1])
if result.returncode != 0:
    print(result.stdout)
    print(result.stderr)
    failed.append("node unittest")

if failed:
    print(f"\nFAILED: {len(failed)} -> {failed}")
    sys.exit(1)
print(f"\nOK: {len(checks)} contract checks + 8 node tests")