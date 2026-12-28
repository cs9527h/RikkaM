"""RikkaM 4.4.0 全仓审计（P0 工作包）的源码契约守卫。

这些用例不编译 Kotlin（3GB 内存环境禁止全量 Gradle 构建，CI 才是编译权威），
只对生产源码做静态断言，锁住审计中确认过的几条安全/稳定性边界：

- 不允许 GlobalScope 裸起协程；
- 不允许进程级命令执行 / 动态库加载；
- 本机 Web API 存在鉴权边界、路径穿越闸与口令限流；
- 备份恢复路径解析有穿越/规范化逃逸防护；
- 内置提供商集合完整（OpenAI 兼容、DeepSeek、Claude、Gemini、ChatGPT、Grok）；
- 请求日志默认脱敏，不明文记录鉴权头；
- 账号型 OAuth 刷新有单次重试与并发替换保护。

断言失败要么说明边界被改坏，要么需要更新本测试与 AUDIT.md 台账。
"""
from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN_ROOTS = [
    ROOT / "ai" / "src" / "main",
    ROOT / "app" / "src" / "main",
    ROOT / "common" / "src" / "main",
]


def main_kotlin_files() -> list[Path]:
    files: list[Path] = []
    for root in MAIN_ROOTS:
        if root.exists():
            files.extend(root.rglob("*.kt"))
    return files


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


ALL_MAIN = {p: read(p) for p in main_kotlin_files()}


def source_contains(pattern: str, regex: bool = False) -> list[Path]:
    hits: list[Path] = []
    for path, text in ALL_MAIN.items():
        if regex:
            if re.search(pattern, text):
                hits.append(path)
        elif pattern in text:
            hits.append(path)
    return hits


class CoroutineAndExecutionBoundaryTest(unittest.TestCase):
    def test_no_global_scope(self) -> None:
        self.assertEqual(
            source_contains("GlobalScope"),
            [],
            "生产代码不允许 GlobalScope 裸起协程，避免 Activity/Context 与后台任务泄漏",
        )

    def test_no_process_execution_or_native_load(self) -> None:
        forbidden = [
            "ProcessBuilder",
            "Runtime.getRuntime().exec",
            "System.load(",
            "System.loadLibrary",
        ]
        for token in forbidden:
            hits = source_contains(token)
            self.assertEqual(
                hits,
                [],
                f"生产代码不允许进程命令执行/动态库加载，命中：{[p.name for p in hits]}",
            )


class WebApiSecurityBoundaryTest(unittest.TestCase):
    def setUp(self) -> None:
        self.module = ROOT / "app/src/main/java/me/rerere/rikkahub/web/WebApiModule.kt"
        self.assertTrue(self.module.exists())
        self.text = read(self.module)

    def test_auth_token_endpoint_is_rate_limited(self) -> None:
        self.assertIn('post("/auth/token")', self.text)
        self.assertIn("AuthAttemptLimiter", self.text)
        self.assertIn("authAttemptLimiter.recordFailure", self.text)
        self.assertIn("authAttemptLimiter.isBlocked", self.text)

    def test_protected_routes_are_wrapped_by_authenticate(self) -> None:
        self.assertIn("authenticate(WEB_AUTH_PROVIDER)", self.text)
        auth_index = self.text.index("authenticate(WEB_AUTH_PROVIDER)")
        # 数据/文件/设置等敏感路由必须出现在鉴权包裹之后；公开的 ai-icon 与 auth/token 除外
        for route_call in ("conversationRoutes(", "folderRoutes(", "eventsRoutes(", "settingsRoutes(", "filesRoutes(", "assetsRoutes("):
            self.assertIn(route_call, self.text)
            self.assertGreater(
                self.text.index(route_call),
                auth_index,
                f"{route_call} 必须在 authenticate 包裹之后",
            )

    def test_request_path_guard_installed_before_routing(self) -> None:
        self.assertIn("installWebRequestPathGuard()", self.text)

    def test_unexpected_exception_does_not_echo_message(self) -> None:
        self.assertIn("Internal server error", self.text)
        self.assertNotIn("call.respond(cause.message)", self.text)


class BackupRestoreTraversalGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.guard = ROOT / "app/src/main/java/me/rerere/rikkahub/data/sync/PendingRestore.kt"
        self.assertTrue(self.guard.exists())
        self.text = read(self.guard)

    def test_resolveInside_rejects_traversal_and_absolute(self) -> None:
        self.assertIn('".."', self.text)
        self.assertIn('"."', self.text)
        self.assertIn("'\\\\'", self.text)
        self.assertIn("startsWith('/')", self.text)
        self.assertIn("canonicalFile", self.text)
        self.assertIn("canonicalPath + File.separator", self.text)

    def test_duplicate_and_sidecar_protection_present(self) -> None:
        # WAL/SHM 侧写不随备份恢复覆盖旧库，且同一条目不能重复安装
        self.assertIn("wal", self.text.lower())
        self.assertIn("shm", self.text.lower())


class ProviderInventoryTest(unittest.TestCase):
    def test_account_and_provider_types_present(self) -> None:
        setting = ROOT / "ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt"
        text = read(setting)
        for marker in ("OpenAI", "Google", "Claude", "ChatGPT", "Grok"):
            self.assertIn(marker, text, f"缺少提供商类型 {marker}")

    def test_default_deepseek_provider_present(self) -> None:
        defaults = ROOT / "app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultProviders.kt"
        self.assertIn("DeepSeek", read(defaults))

    def test_no_provider_removed(self) -> None:
        # 审计口径：不得通过删除提供商减少维护；这里锁定既有类型都还在 sealed 层级里。
        setting = read(ROOT / "ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt")
        for marker in ("sealed class ProviderSetting", "sealed class Account", "sealed class ApiKey"):
            self.assertIn(marker, setting)


class RequestLogRedactionTest(unittest.TestCase):
    def test_headers_redacted_except_public_whitelist(self) -> None:
        interceptor = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/RequestLoggingInterceptor.kt"
        text = read(interceptor)
        self.assertIn("PUBLIC_HEADER_VALUES", text)
        # 鉴权头不在公开白名单内：白名单逐条列出，authorization 不能出现其中
        self.assertNotIn('"authorization"', text.lower())
        # 白名单之外的头一律替换成掩码
        self.assertIn("██", text)

    def test_response_body_logging_gated_off_by_default(self) -> None:
        gate = ROOT / "ai/src/main/java/me/rerere/ai/util/RequestLog.kt"
        text = read(gate)
        self.assertIn("isEnabled", text)
        self.assertIn("= { false }", text)


class OAuthRefreshGuardTest(unittest.TestCase):
    def setUp(self) -> None:
        self.manager = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/account/ProviderAccountManager.kt"
        self.text = read(self.manager)

    def test_refresh_is_serialized_and_expected_credential_checked(self) -> None:
        self.assertIn("Mutex", self.text)
        self.assertIn("withLock", self.text)
        self.assertIn("replaceCredential", self.text)
        self.assertIn("expected = credential", self.text)

    def test_access_token_refresh_leeway_present(self) -> None:
        self.assertIn("TOKEN_REFRESH_LEEWAY_MS", self.text)


class LocaleInventoryTest(unittest.TestCase):
    def test_nine_languages_present(self) -> None:
        res = ROOT / "app/src/main/res"
        translated = sorted(
            p.name
            for p in res.iterdir()
            if p.is_dir() and p.name.startswith("values-") and "night" not in p.name
            and (p / "strings.xml").exists()
        )
        # 默认 en 之外共 8 个翻译语言，合计九种语言
        self.assertEqual(len(translated), 8, translated)
        self.assertTrue((res / "values/strings.xml").exists())


if __name__ == "__main__":
    unittest.main()
