"""RM3-076 / RM3-077 的契约门禁。

这两个功能的价值全在「边界」上：上传必须逐次授权、下载必须过类型与体积校验、
成果必须落在应用自己的目录里、接管之后自动化不能再动页面、在途结果必须作废。
所以这里守的不是界面长相，而是几条一旦被改回去就会悄悄失去保护的结构：

- `ui` 模块的 WebView 必须把 `onShowFileChooser` 与下载回调透出给宿主，
  否则浏览器页拿不到文件请求，功能会静默退化成「点了没反应」；
- 策略层的体积上限、可执行文件黑名单、目录穿越清洗不能被删；
- 下载落盘必须先写 `.part` 再改名，体积上限要在流式读取时再兜一次底；
- 元素动作必须先过 `BrowserTakeoverController` 门禁，并在结果回来时用纪元复核；
- 两个 JVM 单测类必须存在，且覆盖数量不能缩水。
"""

from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
UI_WEBVIEW = ROOT / "ui/src/main/java/me/rerere/ui/webview/WebView.kt"
BROWSER = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/browser"
POLICY = BROWSER / "BrowserFileTransfer.kt"
STORE = BROWSER / "BrowserFileStore.kt"
TRACE = BROWSER / "BrowserExecutionTrace.kt"
PAGE = BROWSER / "BrowserPage.kt"
PANELS = BROWSER / "BrowserTransferPanels.kt"
POLICY_TEST = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/pages/browser/BrowserFileTransferTest.kt"
TRACE_TEST = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/pages/browser/BrowserExecutionTraceTest.kt"
STORE_TEST = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/pages/browser/BrowserFileStoreTest.kt"


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class BrowserFileBridgeTest(unittest.TestCase):
    def test_webview_exposes_file_chooser_and_download_hooks(self):
        source = read(UI_WEBVIEW)
        self.assertIn("var fileChooserHandler", source)
        self.assertIn("var downloadHandler", source)
        self.assertIn("override fun onShowFileChooser", source)
        self.assertIn("setDownloadListener", source)
        # 两个回调都必须真的接上，而不是只声明字段
        self.assertGreaterEqual(source.count("state.downloadHandler?.invoke"), 2)
        self.assertIn("handler(fileChooserParams, filePathCallback)", source)

    def test_chooser_still_falls_back_to_default_when_host_does_not_take_over(self):
        source = read(UI_WEBVIEW)
        self.assertIn("super.onShowFileChooser", source)


class BrowserUploadPolicyTest(unittest.TestCase):
    def test_upload_policy_keeps_limits_and_decisions(self):
        source = read(POLICY)
        self.assertIn("const val MAX_UPLOAD_BYTES", source)
        self.assertIn("const val MAX_DOWNLOAD_BYTES", source)
        for reason in (
            "NOT_WEB_PAGE",
            "EMPTY_FILE",
            "UNKNOWN_SIZE",
            "UPLOAD_TOO_LARGE",
            "TYPE_NOT_ACCEPTED",
            "EXECUTABLE_BLOCKED",
        ):
            self.assertIn(reason, source, reason)

    def test_executable_blacklist_and_inert_quarantine_are_present(self):
        source = read(POLICY)
        self.assertIn("executableExtensions", source)
        for extension in ('"apk"', '"dex"', '"exe"', '"sh"'):
            self.assertIn(extension, source, extension)
        # 网页/脚本类内容只能按纯文本落盘
        self.assertIn("inertExtensions", source)
        self.assertIn('mimeType = "text/plain"', source)
        self.assertIn("quarantined = true", source)

    def test_file_name_sanitizer_blocks_traversal_and_reserved_names(self):
        source = read(POLICY)
        self.assertIn("fun sanitizeFileName", source)
        self.assertIn("substringAfterLast('/')", source)
        self.assertIn("reservedNames", source)
        self.assertIn("fun uniqueFileName", source)
        self.assertIn("fun fileNameFromDisposition", source)
        self.assertIn("percentDecodeUtf8", source)


class BrowserDownloadStorageTest(unittest.TestCase):
    def test_downloads_go_to_dedicated_directory_with_streaming_limit(self):
        source = read(STORE)
        self.assertIn('const val DOWNLOAD_DIR = "browser_downloads"', source)
        self.assertIn("filesDir", source)
        self.assertIn(".part", source)
        self.assertIn("maxBytes", source)
        self.assertIn("copied > maxBytes", source)
        # 落盘后必须改名成正式成果，失败要清掉临时文件
        self.assertIn("renameTo(target)", source)
        self.assertIn("partial.delete()", source)
        self.assertIn("fun savedFile", source)

    def test_store_refuses_to_escape_its_directory(self):
        source = read(STORE)
        self.assertIn("canonicalFile", source)
        self.assertIn("startsWith(base.path + File.separator)", source)


class BrowserExecutionControlTest(unittest.TestCase):
    def test_trace_is_bounded_and_exportable(self):
        source = read(TRACE)
        self.assertIn("class BrowserExecutionTrace", source)
        self.assertIn("droppedCount", source)
        self.assertIn("fun toJsonLines", source)
        self.assertIn("fun outcomeCounts", source)

    def test_takeover_controller_gates_actions_by_epoch(self):
        source = read(TRACE)
        self.assertIn("enum class BrowserControlMode", source)
        self.assertIn("fun guardAutomationStep", source)
        self.assertIn("fun isCurrent(", source)
        for reason in ("TAKEOVER_ACTIVE", "AUTOMATION_STOPPED", "NO_RUN"):
            self.assertIn(reason, source, reason)

    def test_page_gates_element_actions_and_records_every_step(self):
        source = read(PAGE)
        self.assertIn("automationGuard()", source)
        self.assertIn("control.isCurrent(guard.epoch)", source)
        self.assertIn("BrowserActionOutcome.CANCELLED", source)
        self.assertIn("BrowserExecutionTrace()", source)
        self.assertIn("BrowserTakeoverController()", source)
        # 停止/接管/交还三个按钮都要真的连到控制器
        for call in ("control.stop()", "control.takeOver()", "control.release()"):
            self.assertIn(call, source, call)
        self.assertIn("BrowserTracePanel(", source)

    def test_page_requires_explicit_consent_before_upload_and_download(self):
        source = read(PAGE)
        self.assertIn("state.fileChooserHandler", source)
        self.assertIn("state.downloadHandler", source)
        self.assertIn("BrowserUploadConsentDialog(", source)
        self.assertIn("BrowserDownloadConsentDialog(", source)
        # 授权动作必须恰好回调一次 onReceiveValue
        self.assertIn("callback.onReceiveValue(null)", source)
        self.assertIn("callback.onReceiveValue(arrayOf(uri))", source)
        # 浏览器页不许重新打开本机文件访问
        self.assertNotIn("allowFileAccess = true", source)
        self.assertNotIn("allowContentAccess = true", source)

    def test_download_results_can_be_opened_and_exported_through_managed_files(self):
        source = read(PAGE)
        self.assertIn("createManagedFileOpenIntent", source)
        self.assertIn("exportManagedFile", source)
        self.assertIn("BrowserDownloadStatus.SAVED", source)

    def test_panels_render_trace_and_downloads(self):
        source = read(PANELS)
        self.assertIn("fun BrowserTracePanel(", source)
        self.assertIn("fun BrowserDownloadPanel(", source)
        self.assertIn("fun BrowserUploadConsentDialog(", source)
        self.assertIn("fun BrowserDownloadConsentDialog(", source)


class BrowserJvmTestCoverageTest(unittest.TestCase):
    def test_policy_test_covers_the_documented_cases(self):
        source = read(POLICY_TEST)
        count = len(re.findall(r"@Test", source))
        self.assertGreaterEqual(count, 12)
        for case in (
            "sanitizesTraversalAndControlCharacters",
            "parsesContentDispositionVariants",
            "uploadRequiresWebPageKnownSizeAndAcceptedType",
            "uploadBlocksExecutablesUnlessPageExplicitlyAccepts",
            "downloadRejectsNonWebUrlsExecutablesAndEmptyFiles",
            "downloadQuarantinesHtmlAndScriptsAsPlainText",
            "uniqueFileNameNeverOverwrites",
            "ledgerUpdatesStatusCapsAndSurvivesRestart",
        ):
            self.assertIn("fun " + case, source, case)

    def test_trace_test_covers_takeover_state_machine(self):
        source = read(TRACE_TEST)
        count = len(re.findall(r"@Test", source))
        self.assertGreaterEqual(count, 8)
        for case in (
            "dropsOldestEntriesBeyondCapacity",
            "automationStartsAndTakeOverBlocksSteps",
            "stopIsIdempotentAndNeverSelfResumes",
            "userHoldingControlCannotBeOverriddenByNewRun",
        ):
            self.assertIn("fun " + case, source, case)

    def test_store_test_covers_real_file_io(self):
        source = read(STORE_TEST)
        self.assertGreaterEqual(len(re.findall(r"@Test", source)), 3)
        self.assertIn("uniqueTargetNeverOverwritesExistingResults", source)
        self.assertIn("rejectsTraversalNamesWhenResolvingAndDeleting", source)
        self.assertIn("Files.createTempDirectory", source)


if __name__ == "__main__":
    unittest.main()