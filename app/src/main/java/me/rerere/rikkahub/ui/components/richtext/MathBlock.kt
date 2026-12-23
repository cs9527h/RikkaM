package me.rerere.rikkahub.ui.components.richtext

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.bettertext.latex.LatexBlock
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
    val textSize = fontSize.takeOrElse { style.fontSize }
    val textColor = style.color.takeOrElse { LocalContentColor.current }
    val isLongFormula = latex.length > 32 || latex.contains("\\\\") || latex.contains("\\begin") || latex.contains('\n')
    val scrollState = rememberScrollState()

    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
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
                    onClick = { expanded = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = RmSpace.Sm.value, vertical = RmSpace.Hairline.value),
                ) {
                    Text("全屏", style = MaterialTheme.typography.labelSmall)
                }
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("公式查看", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                            TextButton(onClick = {
                                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))
                            }) { Text("复制 LaTeX") }
                            TextButton(onClick = { expanded = false }) { Text("关闭") }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            LatexBlock(
                                latex = latex,
                                modifier = Modifier.padding(RmSpace.Sm.value),
                                fontSize = MaterialTheme.typography.titleLarge.fontSize,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Text(
                        latex,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
