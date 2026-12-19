package me.rerere.rikkahub.ui.components.richtext

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-073 体积审计护栏：原生 WebView 的离线 Mermaid 渲染与 web-ui 懒加载 chunk
 * 必须共用同一份随包脚本，避免在 APK 里存两份 1MB+ 脚本。
 * 合并后仍须保证脚本本身非占位、原生渲染仍走虚拟域名本地资源路径。
 */
class MermaidAssetGuardTest {

    private fun findSharedScript(): File {
        val candidates = listOf(
            File("../web/src/main/resources/static/assets/mermaid-GHXKKRXX-CTeY7BWm.js"),
            File("web/src/main/resources/static/assets/mermaid-GHXKKRXX-CTeY7BWm.js"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("共享 mermaid 脚本不存在: ${candidates.joinToString { it.absolutePath }}")
    }

    @Test
    fun offlineMermaidScriptIsSharedWithWebUi() {
        val script = findSharedScript()
        assertTrue(
            "共享 mermaid 脚本体积异常偏小，疑似被替换成占位文件",
            script.length() > 1_000_000,
        )
        val duplicate = File("src/main/assets/html/mermaid.min.js")
        assertFalse("不应再单独打包重复的 assets/html/mermaid.min.js", duplicate.exists())
    }

    @Test
    fun nativeMermaidComposableReferencesBundledAsset() {
        val source = File(
            "src/main/java/me/rerere/rikkahub/ui/components/richtext/Mermaid.kt",
        )
        val text = source.readText()
        assertTrue("Mermaid.kt 必须注入本地 mermaid.min.js", text.contains("/html/mermaid.min.js"))
    }

    @Test
    fun webViewAssetInterceptorMapsMermaidPathToSharedResource() {
        val candidates = listOf(
            File("../ui/src/main/java/me/rerere/ui/webview/WebViewLocalAssets.kt"),
            File("ui/src/main/java/me/rerere/ui/webview/WebViewLocalAssets.kt"),
        )
        val source = candidates.firstOrNull { it.exists() } ?: error("找不到 WebViewLocalAssets.kt")
        val text = source.readText()
        assertTrue(text.contains("html/mermaid.min.js"))
        assertTrue(text.contains("static/assets/mermaid-GHXKKRXX-CTeY7BWm.js"))
    }
}
