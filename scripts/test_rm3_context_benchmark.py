import json
import os
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from scripts import rm3_context_benchmark as bench


class _Handler(BaseHTTPRequestHandler):
    requests = []
    fail = False

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        payload = json.loads(self.rfile.read(length).decode("utf-8"))
        type(self).requests.append((self.headers.get("Authorization"), payload))
        if type(self).fail:
            body = b'{"error":"synthetic failure"}'
            self.send_response(500)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        body = json.dumps({
            "choices": [{"message": {"role": "assistant", "content": "READY"}}],
            "usage": {
                "prompt_tokens": 1234,
                "completion_tokens": 5,
                "prompt_cache_hit_tokens": 200,
            },
        }).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


class ContextBenchmarkTest(unittest.TestCase):
    def setUp(self):
        _Handler.requests = []
        _Handler.fail = False
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}/v1/chat/completions"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def test_usage_extraction_supports_deepseek_and_openai_shapes(self):
        self.assertEqual(
            {"prompt_tokens": 100, "completion_tokens": 7, "cached_tokens": 40},
            bench.extract_usage({"usage": {"prompt_tokens": 100, "completion_tokens": 7, "prompt_cache_hit_tokens": 40}}),
        )
        self.assertEqual(
            {"prompt_tokens": 90, "completion_tokens": 4, "cached_tokens": 30},
            bench.extract_usage({"usage": {"input_tokens": 90, "output_tokens": 4, "prompt_tokens_details": {"cached_tokens": 30}}}),
        )

    def test_cost_uses_real_usage_and_separate_cached_price(self):
        cost = bench.estimate_cost(
            {"prompt_tokens": 1_000_000, "cached_tokens": 400_000, "completion_tokens": 100_000},
            input_price_per_million=2.0,
            cached_price_per_million=0.5,
            output_price_per_million=8.0,
        )
        self.assertAlmostEqual(0.6 * 2.0 + 0.4 * 0.5 + 0.1 * 8.0, cost, places=6)
        self.assertIsNone(bench.estimate_cost({"prompt_tokens": 1}, None, None, None))

    def test_build_messages_grows_with_target_budget(self):
        small = bench.build_messages(1000)
        large = bench.build_messages(50000)
        self.assertLess(len(small[1]["content"]), len(large[1]["content"]))
        self.assertGreater(len(large[1]["content"]), 100_000)
        with self.assertRaises(ValueError):
            bench.build_messages(10)

    def test_cli_runs_against_real_http_endpoint_and_records_usage(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = os.path.join(tmp, "report.json")
            _Handler.requests = []
            env_key = "RM3_TEST_BENCH_KEY"
            os.environ[env_key] = "fixture-key"
            try:
                code = bench.main([
                    "--provider", "openai-compatible",
                    "--base-url", self.base,
                    "--model", "fixture-model",
                    "--targets", "256",
                    "--intervals", "0",
                    "--repeats", "1",
                    "--api-key-env", env_key,
                    "--input-price", "2",
                    "--cached-input-price", "0.5",
                    "--output-price", "8",
                    "--out", out,
                ])
            finally:
                os.environ.pop(env_key, None)
            self.assertEqual(0, code)
            with open(out, encoding="utf-8") as handle:
                report = json.load(handle)
            self.assertEqual("completed", report["status"])
            self.assertEqual(1, report["summary"]["successful_runs"])
            self.assertEqual(0, report["summary"]["failed_runs"])
            self.assertEqual(1234, report["runs"][0]["usage"]["prompt_tokens"])
            self.assertEqual(200, report["runs"][0]["usage"]["cached_tokens"])
            self.assertEqual(1, len(_Handler.requests))
            auth, payload = _Handler.requests[0]
            self.assertEqual("Bearer fixture-key", auth)
            self.assertEqual("fixture-model", payload["model"])
            self.assertEqual("READY", report["runs"][0]["response_preview"])

    def test_missing_key_is_blocked_and_writes_no_report(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = os.path.join(tmp, "report.json")
            env_key = "RM3_TEST_MISSING_KEY"
            os.environ.pop(env_key, None)
            code = bench.main([
                "--provider", "openai-compatible",
                "--base-url", self.base,
                "--targets", "256",
                "--intervals", "0",
                "--api-key-env", env_key,
                "--out", out,
            ])
            self.assertEqual(2, code)
            self.assertFalse(os.path.exists(out))
            self.assertEqual([], _Handler.requests)

    def test_server_failure_is_reported_not_hidden(self):
        _Handler.fail = True
        with tempfile.TemporaryDirectory() as tmp:
            out = os.path.join(tmp, "report.json")
            os.environ["RM3_TEST_BENCH_KEY"] = "fixture-key"
            try:
                code = bench.main([
                    "--provider", "openai-compatible",
                    "--base-url", self.base,
                    "--targets", "256",
                    "--intervals", "0",
                    "--api-key-env", "RM3_TEST_BENCH_KEY",
                    "--out", out,
                ])
            finally:
                os.environ.pop("RM3_TEST_BENCH_KEY", None)
            self.assertEqual(1, code)
            with open(out, encoding="utf-8") as handle:
                report = json.load(handle)
            self.assertEqual("failed", report["status"])
            self.assertEqual(1, report["summary"]["failed_runs"])
            self.assertIn("HTTP 500", report["runs"][0]["error"])


if __name__ == "__main__":
    unittest.main()
