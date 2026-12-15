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
RUNTIME = BROWSER / "BrowserAutomationRuntime.kt"
TRACE_STORE = BROWSER / "BrowserTraceStore.kt"
REPORTER = BROWSER / "BrowserRunReporter.kt"
SECURITY = BROWSER / "BrowserSecurityPolicy.kt"
TEST_DIR = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/pages/browser"
ANDROID_TEST_DIR = ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/browser"
BATCH_SCRIPT = ROOT / "scripts/ci/run_instrumented_test_batch.sh"
DAILY_BUILD = ROOT / ".github/workflows/daily-build.yml"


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
        # 门禁/纪元复核已经收进 runtime，页面只负责把动作交给它。
        self.assertIn("BrowserAutomationRuntime(", source)
        self.assertIn("BrowserExecutionTrace()", source)
        self.assertIn("BrowserTakeoverController()", source)
        for call in ("runtime.stop()", "runtime.takeOver()", "runtime.release()", "runtime.startRun("):
            self.assertIn(call, source, call)
        self.assertIn("BrowserTracePanel(", source)
        # 停止后必须由用户显式「重新开始」，不能让自动化自己恢复。
        self.assertIn("onRestart", source)
        self.assertIn("runReporter.stop(", source)
        self.assertIn("runReporter.start(", source)

    def test_page_requires_explicit_consent_before_upload_and_download(self):
        source = read(PAGE)
        self.assertIn("state.fileChooserHandler", source)
        self.assertIn("state.downloadHandler", source)
        self.assertIn("BrowserUploadConsentDialog(", source)
        self.assertIn("BrowserDownloadConsentDialog(", source)
        # 授权动作必须恰好回调一次 onReceiveValue
        self.assertIn("callback.onReceiveValue(null)", source)
        self.assertIn("callback.onReceiveValue(accepted.toTypedArray())", source)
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


class BrowserAutomationEntrypointScanTest(unittest.TestCase):
    """RM3-077 第 3 条：BrowserPage 的每个自动化入口都必须经 runtime 过门禁。

    这条用静态扫描守，因为它最容易被「顺手加一个 evaluate」绕回去：
    页面里只允许存在一处 `evaluateJavascript`（在 BrowserScriptRunner 里），
    派发只允许出现在 runAction / runtime.execute 上，导航也只能在 runtime 的 runner 里 loadUrl。
    """

    AUTOMATION_KINDS = ("EXTRACT", "SCAN", "SCROLL", "CLICK", "TYPE", "NAVIGATE", "UPLOAD", "DOWNLOAD")

    def test_page_has_exactly_one_evaluatejavascript_and_it_is_the_runner(self):
        source = read(PAGE)
        self.assertEqual(
            1,
            source.count("evaluateJavascript("),
            "页面里只允许出现一处 evaluateJavascript 调用（BrowserScriptRunner 内部）",
        )
        index = source.index("evaluateJavascript(")
        window = source[max(0, index - 500): index + 200]
        self.assertIn("BrowserScriptRunner", window)
        self.assertIn("callback(raw)", source)
        self.assertNotIn("fun evaluate(", source, "不允许再写一个 evaluate 包装绕开 runtime")

    def test_every_automation_kind_is_dispatched_through_the_runtime(self):
        source = read(PAGE)
        for kind in self.AUTOMATION_KINDS:
            self.assertIn(f"BrowserActionKind.{kind}", source, kind)
        self.assertIn("fun runAction(", source)
        start = source.index("fun runAction(")
        body = source[start:start + 1_200]
        self.assertIn("runtime.execute(", body)
        self.assertIn("origin = BrowserActionOrigin.AUTOMATION", body)
        self.assertIn("runner = scriptRunner", body)
        # 带脚本的入口之外，事件/导航也走 runtime.execute
        self.assertGreaterEqual(source.count("runtime.execute("), 3)

    def test_file_callbacks_go_through_the_gate(self):
        source = read(PAGE)
        self.assertIn("state.fileChooserHandler", source)
        self.assertIn("state.downloadHandler", source)
        self.assertGreaterEqual(source.count("origin = runtime.pageEventOrigin()"), 2)
        # 没有脚本的回调必须用 noop runner，不能顺手塞一段 JS 进渲染进程
        self.assertIn("BrowserScriptRunner { _, callback -> callback(null) }", source)
        self.assertIn("MODE_OPEN_MULTIPLE", source)
        self.assertIn("OpenMultipleDocuments", source)
        self.assertIn("persistUploadPermission(", source)
        self.assertIn("BrowserUploadSizeGuard.probe(", source)
        self.assertIn("BrowserFilePolicy.decideUploadBatch(", source)
        self.assertIn("BrowserRedirectPolicy", read(STORE))
        self.assertIn("createTraceShareIntent(", source)

    def test_navigation_does_not_bypass_the_runtime(self):
        source = read(PAGE)
        self.assertEqual(1, source.count("state.loadUrl("))
        index = source.index("state.loadUrl(")
        window = source[max(0, index - 600): index + 120]
        self.assertIn("runtime.execute(", window)
        self.assertIn("runner = BrowserScriptRunner", window)
        # 地址栏导航是用户操作，不能被判定成自动化
        self.assertIn("origin = BrowserActionOrigin.USER", window)

    def test_runtime_centralizes_gate_token_and_epoch(self):
        source = read(RUNTIME)
        self.assertIn("controller.guardAutomationStep()", source)
        self.assertIn("BrowserRunToken.guardedScript(", source)
        self.assertIn("controller.isCurrent(guard.epoch)", source)
        self.assertIn("STALE_EPOCH", source)
        self.assertIn("BrowserRunToken.CANCELLED_ERROR", source)
        # 停止后不自动重启：ensureAutomationRun 只认 IDLE
        start = source.index("private fun ensureAutomationRun")
        body = source[start:start + 500]
        self.assertIn("BrowserControlMode.IDLE", body)
        self.assertNotIn("BrowserControlMode.STOPPED", body)
        # WebView 无法强制终止已进入渲染进程的 JS：这条边界必须写在代码里
        self.assertIn("没有办法强制终止", source)

    def test_irreversible_actions_are_marked_and_never_replayed(self):
        source = read(RUNTIME)
        for kind in ("CLICK", "NAVIGATE", "UPLOAD", "DOWNLOAD"):
            self.assertIn(f"BrowserActionKind.{kind},", source, kind)
        self.assertIn("planReplay", source)
        self.assertIn("IRREVERSIBLE", source)
        self.assertIn("replayableAfterStop", source)

    def test_trace_store_redacts_and_rotates(self):
        source = read(TRACE_STORE)
        self.assertIn("run-${safeRunId(runId)}.jsonl", source)
        self.assertIn("DEFAULT_MAX_FILE_BYTES", source)
        self.assertIn("DEFAULT_MAX_RUNS", source)
        self.assertIn("fun loadLatest", source)
        self.assertIn("fun latestRunId", source)
        self.assertIn("fun export", source)
        self.assertIn("BrowserTraceRedactor", source)
        for key in ("token", "cookie", "authorization", "password", "secret"):
            self.assertIn(key, source, key)
        self.assertIn("substringBefore('#')", source)

    def test_download_repository_is_cancellable_and_sniffs_content(self):
        source = read(STORE)
        self.assertIn("BrowserRedirectPolicy.next(", source)
        self.assertIn("BrowserContentSniffer.review(", source)
        self.assertIn(".part", source)
        self.assertIn("fun cleanupOrphans", source)
        self.assertIn("ensureActive()", source)
        self.assertIn("CONNECT_TIMEOUT_MS", source)
        self.assertIn("READ_TIMEOUT_MS", source)
        self.assertIn("fun reserveTarget", source)

    def test_run_lifecycle_is_reported_into_automation_history(self):
        source = read(REPORTER)
        self.assertIn("AutomationRunRecord", source)
        self.assertIn("AutomationRunHistory", source)
        self.assertIn("AutomationFailureCategory.CANCELLED", source)
        self.assertIn("fun toHistoryRecord", source)
        # 不许为了这个功能动已发布的数据库 schema
        self.assertNotIn("RoomDatabase", source)
        self.assertNotIn("import androidx.room", source)

    def test_security_policy_covers_redirect_mime_and_bombs(self):
        source = read(SECURITY)
        for needle in ("INSECURE_DOWNGRADE", "dropCredentials", "EXECUTABLE_CONTENT", "ARCHIVE_NOTE", "MAX_HOPS"):
            self.assertIn(needle, source, needle)
        policy = read(POLICY)
        self.assertIn("formatChars", policy, "双向/零宽字符必须被剥掉")
        self.assertIn("MAX_UPLOAD_FILES", policy)
        self.assertIn("fun probe", policy)

    def test_instrumented_classes_are_wired_into_the_ci_batch(self):
        classes = (
            "BrowserTakeoverInstrumentedTest",
            "BrowserFileTransferInstrumentedTest",
            "BrowserTraceStoreInstrumentedTest",
        )
        script = read(BATCH_SCRIPT)
        self.assertIn("browser", script)
        self.assertIn("documents", script)
        workflow = read(DAILY_BUILD)
        for name in classes:
            path = ANDROID_TEST_DIR / f"{name}.kt"
            self.assertTrue(path.is_file(), f"缺少仪器化类 {name}")
            self.assertIn("@Test", read(path), name)
            self.assertIn(f"me.rerere.rikkahub.ui.pages.browser.{name}", workflow, name)
            # 类名列表在 workflow 的批次调用里；脚本只负责按类逐个跑。
            self.assertIn(name, workflow, name)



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

    def test_runtime_test_covers_the_real_call_chain(self):
        source = read(TEST_DIR / "BrowserAutomationRuntimeTest.kt")
        self.assertGreaterEqual(len(re.findall(r"@Test", source)), 11)
        for case in (
            "automationStepPassesGateAndRunsTokenGuardedScript",
            "takeOverBlocksAutomationBeforeScriptReachesRenderProcess",
            "staleEpochResultIsDroppedAfterTakeOver",
            "stoppedRunDoesNotRestartItself",
            "explicitRestartAfterStopUsesFreshRunAndToken",
            "fileCallbackEventsGoThroughTheSameGate",
            "inputTextNeverEntersTheTrace",
            "concurrentStopOnlySucceedsOnce",
            "replayPlanKeepsIrreversibleActionsOutOfReplay",
        ):
            self.assertIn("fun " + case, source, case)
        # 边界必须写在测试注释里，避免以后有人以为这里证明了「JS 被杀死」
        self.assertIn("无法强制终止", source)

    def test_state_machine_test_covers_stop_takeover_release_and_epoch(self):
        source = read(TEST_DIR / "BrowserTakeoverStateMachineTest.kt")
        self.assertGreaterEqual(len(re.findall(r"@Test", source)), 10)
        for case in (
            "takeOverPausesAutomationUntilUserReleases",
            "stopIsTerminalForTheCurrentRun",
            "restartAfterStopOnlyHappensOnExplicitCall",
            "everyTransitionAdvancesEpochSoAsyncResultsCanBeDiscarded",
            "concurrentStopIsIdempotent",
        ):
            self.assertIn("fun " + case, source, case)

    def test_trace_security_and_upload_tests_cover_the_second_stage(self):
        expectations = {
            "BrowserTraceStoreTest.kt": (
                7,
                (
                    "appendWritesRedactedJsonLinesAndLoadRestoresThem",
                    "prunesToTheMostRecentRuns",
                    "trimsSingleFileWhenItExceedsTheByteBudget",
                    "exportCopiesTheRedactedFileForSharing",
                    "memoryTraceKeepsOnlyTheNewestTwoHundredEntries",
                    "redactorMasksSensitiveQueryKeysAndDropsFragments",
                ),
            ),
            "BrowserSecurityPolicyTest.kt": (
                11,
                (
                    "crossOriginRedirectDropsCookieAndAuthorization",
                    "httpsToHttpDowngradeIsRejected",
                    "executablesAreBlockedWhateverTheDeclaredType",
                    "htmlPretendingToBeAnImageIsQuarantinedAsPlainText",
                    "archivePretendingToBeAnImageIsStoredAsOctetStream",
                    "fileNamesWithCrLfQuotesAndBidiOverridesAreNeutralized",
                ),
            ),
            "BrowserUploadBatchTest.kt": (
                7,
                (
                    "everyFileInTheBatchIsCheckedOnItsOwn",
                    "extraFilesBeyondTheCapAreExplicitlyDenied",
                    "unknownSizeIsMeasuredUpToTheLimitAndAbortsEarly",
                ),
            ),
        }
        for filename, (minimum, cases) in expectations.items():
            source = read(TEST_DIR / filename)
            self.assertGreaterEqual(len(re.findall(r"@Test", source)), minimum, filename)
            for case in cases:
                self.assertIn("fun " + case, source, f"{filename}: {case}")

    def test_store_test_covers_real_file_io(self):
        source = read(STORE_TEST)
        self.assertGreaterEqual(len(re.findall(r"@Test", source)), 3)
        self.assertIn("uniqueTargetNeverOverwritesExistingResults", source)
        self.assertIn("rejectsTraversalNamesWhenResolvingAndDeleting", source)
        self.assertIn("Files.createTempDirectory", source)


if __name__ == "__main__":
    unittest.main()