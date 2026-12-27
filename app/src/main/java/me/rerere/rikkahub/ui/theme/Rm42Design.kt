package me.rerere.rikkahub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * RikkaM 4.2 reading-first visual system.
 *
 * The values here are intentionally semantic instead of being scattered through
 * chat/message/rich-media composables:
 * - assistant answers are read directly on the page surface (no nested card);
 * - user turns use one neutral bubble rather than a saturated primary card;
 * - panels, code blocks and media share one restrained radius / hairline scale;
 * - reading width and rhythm match a comfortable phone conversation column.
 */
object Rm42Design {
    /** Maximum reading column on tablets / foldables; phones fill the available width. */
    val readingMaxWidth = 760.dp

    /** User turns never monopolise the reading measure on wide screens. */
    const val userBubbleMaxWidthFraction = 0.84f

    /** User message bubble: symmetric, generous, no chat tail. */
    val userBubbleRadius = 22.dp
    val userBubblePaddingHorizontal = 16.dp
    val userBubblePaddingVertical = 10.dp

    /** Assistant legacy bubble / inline panels. */
    val assistantBubbleRadius = 18.dp
    val assistantBubblePaddingHorizontal = 14.dp
    val assistantBubblePaddingVertical = 12.dp

    /** Shared surface language for charts, tables, formulas and code. */
    val panelRadius = 18.dp
    val cardRadius = 16.dp
    val codeRadius = 14.dp
    val compactRadius = 12.dp
    val pillRadius = 999.dp

    /** ChatGPT-like composer: one soft pill instead of stacked toolbars. */
    val composerRadius = 28.dp
    val composerContentRadius = 22.dp
    val composerHorizontalPadding = 12.dp
    val composerBottomPadding = 10.dp

    /** Reading typography rhythm (sp values are multiplied by user font scale where applicable). */
    const val readingBodySizeSp = 16f
    const val readingBodyLineHeightSp = 24f

    /** 4.2.1 rich-media interaction and result semantics (same Material3 color roles). */
    val controlMinTouchTarget = 48.dp
    val sliderTrackHeight = 4.dp
    val sliderThumbSize = 20.dp
    val sliderTrackInactiveAlpha = 0.28f
    val resultHeroMinHeight = 72.dp
    val resultCellMinHeight = 60.dp
    val resultCellRadius = 14.dp
    val resultHairlineAlpha = 0.42f

    // One restrained surface scale for results, chart frames and controls.
    val resultPrimarySurface: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val resultSecondarySurface: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)

    val chartAxisColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline.copy(alpha = 0.48f)

    val chartGridColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)

    val chartLabelColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

    val sliderActiveColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)

    val sliderInactiveColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = sliderTrackInactiveAlpha)

    val sliderThumbColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface

    val sliderThumbBorderColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary

    val blockGap = RmSpace.Lg.value
    val sectionGap = RmSpace.Xxl.value

    // Material color roles keep light/dark contrast correct without a parallel palette.
    val userBubbleColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerHighest

    val assistantBubbleColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val panelColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val elevatedPanelColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer

    val composerColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val codeBlockColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val hairlineColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

    val subtleHairlineColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)

    val mutedContentColor: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant

    val readingShape: RoundedCornerShape get() = RoundedCornerShape(userBubbleRadius)
    val panelShape: RoundedCornerShape get() = RoundedCornerShape(panelRadius)
    val cardShape: RoundedCornerShape get() = RoundedCornerShape(cardRadius)
    val codeShape: RoundedCornerShape get() = RoundedCornerShape(codeRadius)
    val compactShape: RoundedCornerShape get() = RoundedCornerShape(compactRadius)
    val composerShape: RoundedCornerShape get() = RoundedCornerShape(composerRadius)
    val composerContentShape: RoundedCornerShape get() = RoundedCornerShape(composerContentRadius)
}