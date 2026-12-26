package me.rerere.rikkahub.ui.components.richtext

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.bettertext.latex.LatexBlock
import me.rerere.rikkahub.ui.components.rm4.rm4UiText
import me.rerere.rikkahub.ui.theme.RmInset
import me.rerere.rikkahub.ui.theme.RmSpace

/** 块级公式：居中显示，长公式横向滚动，支持全屏查看与复制 LaTeX；字号和颜色默认跟随当前文字样式。 */
@Composable
fun MathBlock(
    latex: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified
) {
    val style = LocalTextStyle.current
    val context = LocalContext.current
    var expanded by rememberSaveable(latex) { mutableStateOf(false) }
    var showSource by rememberSaveable(latex) { mutableStateOf(false) }
    val textSize = fontSize.takeOrElse { style.fontSize }
    val textColor = style.color.takeOrElse { LocalContentColor.current }
    val isLongFormula = latex.length > 32 || latex.contains("\\\\") || latex.contains("\\begin") || latex.contains('\n')

    Column(modifier = modifier) {
        // The formula keeps the entire available width. The action sits below it,
        // and LatexBlock remains the only horizontal scrolling owner.
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
        ) {
            LatexBlock(
                latex = latex,
                modifier = Modifier.padding(RmSpace.Sm.value),
                fontSize = textSize,
                color = textColor,
            )
        }
        if (isLongFormula) {
            TextButton(
                onClick = { showSource = false; expanded = true },
                modifier = Modifier.align(Alignment.End),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = RmSpace.Sm.value, vertical = RmSpace.Hairline.value),
            ) {
                Text(rm4UiText("全屏", "Full screen"), style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (expanded) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(RmSpace.Md.value),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = RmInset.Tight.dp,
                shape = MaterialTheme.shapes.large,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(RmSpace.Md.value),
                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                    ) {
                        Text(rm4UiText("公式查看", "Formula"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = {
                            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))
                        }) { Text(rm4UiText("复制 LaTeX", "Copy LaTeX")) }
                        TextButton(onClick = { expanded = false }) { Text(rm4UiText("关闭", "Close")) }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            LatexBlock(
                                latex = latex,
                                modifier = Modifier.padding(RmSpace.Sm.value),
                                fontSize = textSize,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = { showSource = !showSource }) {
                            Text(if (showSource) rm4UiText("隐藏 LaTeX 源码", "Hide LaTeX source")
                                 else rm4UiText("显示 LaTeX 源码", "Show LaTeX source"))
                        }
                        if (showSource) {
                            Text(
                                latex,
                                modifier = Modifier.testTag("rm42-formula-source"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
