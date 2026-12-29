package me.rerere.rikkahub.ui.a11y

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/**
 * 4.4.1 回归：关于/更新/安装页的格式化文案在九种语言下都必须能被 String.format 消费。
 *
 * 4.4.0 的 zh / zh-rTW / ja / ko / th 把字面百分号写成了 `%`（应为 `%%`），
 * 下载状态渲染时抛 UnknownFormatConversionException 直接闪退。这里直接读取真实资源并
 * 执行与 Compose stringResource 相同的 String.format 路径，不依赖静态正则或 mock。
 */
@RunWith(AndroidJUnit4::class)
class StringFormatSafetyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val locales = listOf(
        "en", "zh", "zh-TW", "ja", "ko", "th", "de", "ru", "ar",
    )

    private val token = Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z%]")

    private fun localized(localeTag: String): Context {
        val locale = if (localeTag == "zh-TW") Locale.forLanguageTag("zh-TW") else Locale.forLanguageTag(localeTag)
        val configuration = Configuration(context.resources.configuration).apply {
            setLocale(locale)
        }
        return context.createConfigurationContext(configuration)
    }

    private fun formatWithDummyArgs(locale: Locale, raw: String): String {
        val tokens = token.findAll(raw).map { it.value }.toList()
        val leftovers = token.replace(raw, "")
        assertFalse("非法 % 格式符: $raw", leftovers.contains('%'))
        val positional = Regex("%(\\d+)\\$")
        var maxPosition = 0
        for (spec in tokens) {
            val position = positional.find(spec)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (position > maxPosition) maxPosition = position
        }
        val sequentialCount = tokens.count { !it.endsWith("%") && !it.endsWith("n") }
        val args = Array<Any>(maxOf(maxPosition, sequentialCount)) { "x" }
        var plainIndex = 0
        for (spec in tokens) {
            if (spec == "%%" || spec.endsWith("n")) continue
            val position = positional.find(spec)?.groupValues?.get(1)?.toIntOrNull() ?: (++plainIndex)
            if (position !in 1..args.size) continue
            args[position - 1] = when (spec.last()) {
                'd' -> position
                'f' -> 1.5f
                'n' -> "\n"
                else -> "x"
            }
        }
        if (tokens.isEmpty() || (tokens.size == 1 && tokens[0].endsWith("%"))) return raw
        return String.format(locale, raw, *args)
    }

    @Test
    fun aboutAndUpdateStringsFormatInAllLocales() {
        val resourceIds = R.string::class.java.fields
            .filter { it.type == Int::class.javaPrimitiveType }
            .filter { it.name.startsWith("about_page_") || it.name.startsWith("update_install_") }
            .map { it.getInt(null) to it.name }
        assertFalse("没有找到 about/update 资源键", resourceIds.isEmpty())
        for (tag in locales) {
            val ctx = localized(tag)
            val locale = ctx.resources.configuration.locales[0] ?: Locale.ROOT
            for ((id, name) in resourceIds) {
                val raw = ctx.getString(id)
                formatWithDummyArgs(locale, raw)
                // 真实运行路径：stringResource(id, arg1, arg2[, arg3]) 的调用形态。
                if (name == "about_page_idle_versioncode") {
                    // BuildConfig.VERSION_CODE 是 String 类型字段（构建脚本显式 buildConfigField("String", ...)）。
                    // 资源若声明 %d，Android Resources.getString 会在关于页空闲状态直接抛 IllegalFormatConversionException。
                    String.format(locale, raw, BuildConfig.VERSION_CODE)
                }
                if (name == "about_page_downloading_percent") {
                    String.format(locale, raw, "4.4.1", 42)
                }
                if (name == "about_page_download_progress") {
                    String.format(locale, raw, "1.0 MB", "2.0 MB", 50)
                }
            }
        }
    }
}
