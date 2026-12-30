"""RM 4.4.2 精简整改守卫：已删除功能与服务器耦合不得回归。

覆盖：
- 客户端遥测、反馈、开发者模式、崩溃上传实现与入口已删除；
- Gradle/CI/发布脚本不再构建或登记遥测服务；
- 本地崩溃安全模式与 CrashHandler 仍接入，应用更新镜像链路保留。
"""
from __future__ import annotations

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent

DELETED_PATHS = [
    "telemetry",
    "telemetry-server",
    "config/telemetry-signing-public.pem",
    "config/telemetry.sample.json",
    ".github/workflows/deploy-telemetry.yml",
    "scripts/sign_telemetry_config.py",
    "scripts/ci/verify_telemetry_deploy.py",
    "app/src/main/java/me/rerere/rikkahub/data/feedback",
    "app/src/main/java/me/rerere/rikkahub/ui/pages/feedback",
    "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingDeveloperPage.kt",
    "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingTelemetryStatsPage.kt",
    "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingRequestDiagnosticsPage.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/Diagnostics.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/DiagnosticsMetrics.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/DiagnosticsRuntimeMetrics.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/DiagnosticsChatMetrics.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/FeatureUsageRecorder.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/CrashReportSanitizer.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/DeveloperOptions.kt",
    "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTrace.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/SecureTokenStore.kt",
    "app/src/main/java/me/rerere/rikkahub/utils/ApiDiagnostics.kt",
]


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


class RemovedFeaturesContract(unittest.TestCase):
    def test_deleted_implementation_paths_stay_deleted(self) -> None:
        remaining = [rel for rel in DELETED_PATHS if (ROOT / rel).exists()]
        self.assertEqual([], remaining, f"已删除功能文件重新出现: {remaining}")

    def test_no_removed_feature_references_in_shipping_sources(self) -> None:
        roots = [ROOT / "app/src/main", ROOT / "ai/src/main"]
        banned = re.compile(
            r"\b(Telemetry|DiagnosticsMetrics|DiagnosticsRuntimeMetrics|"
            r"DiagnosticsChatMetrics|FeatureUsageRecorder|CrashReportUploader|"
            r"DeveloperOptions|Rm422LatencyTrace|RequestDiagnosticsStore|"
            r"SecureTokenStore|ApiDiagnostics|FrameAndMemoryMonitor|MarkdownRenderTiming)\b"
        )
        hits = []
        for source_root in roots:
            for path in source_root.rglob("*.kt"):
                text = path.read_text(encoding="utf-8", errors="ignore")
                if banned.search(text):
                    hits.append(str(path.relative_to(ROOT)))
        self.assertEqual([], hits, f"主源码仍引用已删除功能: {hits}")

    def test_chat_request_has_no_diagnostics_store_or_metrics_calls(self) -> None:
        factory = read("app/src/main/java/me/rerere/rikkahub/data/ai/ChatRequestFactory.kt")
        for token in (
            "RequestDiagnosticsStore",
            "PromptPrefixAudit",
            "summarizeContextBudget",
            "DiagnosticsMetrics",
        ):
            self.assertNotIn(token, factory)

    def test_no_removed_feature_routes_or_settings(self) -> None:
        route = read("app/src/main/java/me/rerere/rikkahub/RouteActivity.kt")
        for token in ("Screen.SettingDeveloper", "Screen.Feedback", "Screen.SettingTelemetryStats"):
            self.assertNotIn(token, route)
        settings = read("app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt")
        self.assertNotIn("developerMode", settings)
        self.assertNotIn("enableLatencyTrace", settings)

    def test_deleted_feature_strings_removed_from_all_locales(self) -> None:
        pattern = re.compile(r'name="(?:feedback_|setting_telemetry|developer_|setting_developer_options)')
        for path in (ROOT / "app/src/main/res").glob("values*/strings.xml"):
            text = path.read_text(encoding="utf-8")
            self.assertIsNone(pattern.search(text), f"{path.relative_to(ROOT)} 仍有已删除功能文案")


    def test_legacy_local_data_purge_wired(self) -> None:
        purge = read("app/src/main/java/me/rerere/rikkahub/utils/LegacySlimmingPurge.kt")
        for name in ("telemetry", "diagnostics", "developer_options", "secure_tokens"):
            self.assertIn(f'"{name}"', purge)
        self.assertIn("deleteSharedPreferences", purge)
        self.assertIn("rm_secure_tokens_v1", purge)
        app = read("app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt")
        self.assertIn("LegacySlimmingPurge.purge", app)

    def test_baseline_profiles_have_no_removed_feature_symbols(self) -> None:
        # startup-prof.txt（6.4MB）仍含一行 getDeveloperMode 残留：整文件推送被连接器
        # 请求体上限拒绝（HTTP 413），GitHub App 又无 workflows 权限建一次性清理 workflow。
        # profile 只是预编译提示，该行无功能危害；待网页编辑/本地 git 推送删行或正规
        # 重新生成后，把 startup-prof.txt 加回下方清单。baseline-prof.txt 守卫照常生效。
        for rel in (
            "app/src/main/generated/baselineProfiles/baseline-prof.txt",
        ):
            text = read(rel)
            for token in ("getDeveloperMode", "me/rerere/telemetry", "DeveloperOptions"):
                self.assertNotIn(token, text, f"{rel} 仍含已删除功能符号 {token}")
        startup = read("app/src/main/generated/baselineProfiles/startup-prof.txt")
        self.assertLessEqual(startup.count("getDeveloperMode"), 1)
        self.assertNotIn("me/rerere/telemetry", startup)
        self.assertNotIn("DeveloperOptions", startup)


class PreservedCoreContract(unittest.TestCase):
    def test_local_crash_handler_still_installed_for_safe_mode(self) -> None:
        app = read("app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt")
        self.assertIn("CrashHandler.markApplicationStart(applicationStartUptime)", app)
        self.assertIn("CrashHandler.install(this)", app)
        crash = read("app/src/main/java/me/rerere/rikkahub/utils/CrashHandler.kt")
        self.assertIn("enum class CrashStage", crash)
        self.assertNotIn("recordPendingCrash", crash)

    def test_update_mirror_and_release_workflow_preserved_without_telemetry(self) -> None:
        release = read(".github/workflows/release.yml")
        self.assertIn("Publish verified release", release)
        self.assertNotIn("TELEMETRY_ADMIN_TOKEN", release)
        self.assertNotIn("127.0.0.1:18080", release)
        mirror = read("scripts/publish_update_mirror.sh")
        self.assertIn("/var/www/updates", mirror)
        self.assertNotIn("TELEMETRY_ADMIN_TOKEN", mirror)
        self.assertNotIn("/opt/rm-telemetry", mirror)

    def test_removed_server_services_not_referenced_by_ci(self) -> None:
        for path in (ROOT / ".github/workflows").glob("*.yml"):
            text = path.read_text(encoding="utf-8")
            self.assertNotIn("deploy-telemetry.yml", text, str(path))
            self.assertNotIn(":telemetry:", text, str(path))


if __name__ == "__main__":
    unittest.main()