package me.rerere.rikkahub.ui.theme

import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.DisplaySetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 4.2.0 视觉 token 的确定性约束：与既有 RmTokens 标度保持兼容。 */
class Rm42DesignContractTest {
    @Test
    fun readingWidthAndBubbleBoundsStayUsableAcrossViewports() {
        assertTrue("阅读列宽不能超过 760dp 的舒适行长", Rm42Design.readingMaxWidth <= 760.dp)
        assertTrue("阅读列宽至少能容纳常规手机", Rm42Design.readingMaxWidth >= 600.dp)
        assertTrue("用户气泡不应占满正文阅读列", Rm42Design.userBubbleMaxWidthFraction in 0.72f..0.86f)
    }

    @Test
    fun radiiAndPaddingsFormOneVisualSystem() {
        assertTrue("输入栏圆角应大于面板圆角", Rm42Design.composerRadius > Rm42Design.panelRadius)
        assertTrue("面板圆角应大于代码块圆角", Rm42Design.panelRadius > Rm42Design.codeRadius)
        assertTrue("代码块圆角应大于紧凑块圆角", Rm42Design.codeRadius > Rm42Design.compactRadius)
        assertTrue("用户气泡圆角应大于常规卡片圆角", Rm42Design.userBubbleRadius > Rm42Design.cardRadius)
        assertTrue("用户气泡内边距应保证触控舒适", Rm42Design.userBubblePaddingHorizontal >= 14.dp)
        assertTrue("用户气泡垂直内边距应避免文字贴边", Rm42Design.userBubblePaddingVertical >= 8.dp)
    }

    @Test
    fun readingFirstHeaderIsOptInWithoutBreakingLegacyAvatarSettings() {
        val display = DisplaySetting()
        assertFalse("4.2 默认不渲染每条消息的重复身份栏", display.showMessageIdentityHeader)
        // 旧开关保留，开启身份栏后仍可控制头像/模型图标/模型名称。
        assertTrue(display.showUserAvatar)
        assertTrue(display.showModelIcon)
        assertTrue(display.showModelName)
    }

    @Test
    fun chatSpacingTokensKeepHierarchyAndGrid() {
        val spacing = RmSpacingTokens()
        assertTrue(spacing.messageVertical.value > 0.dp)
        assertTrue(spacing.messageVertical.value < spacing.messageSameRoleGap.value)
        assertTrue(spacing.messageSameRoleGap.value < spacing.messageRoleChangeGap.value)
        listOf(
            spacing.messageVertical,
            spacing.messageSameRoleGap,
            spacing.messageRoleChangeGap,
        ).forEach { space ->
            assertEquals("间距 token 必须落在 ${RmSpace.GRID_DP}dp 栅格", 0, space.dp % RmSpace.GRID_DP)
        }
        // 既有契约依赖的档位不随视觉重塑改变。
        assertEquals(RmSpace.Xs, RmChatTokens().contentBlockGap)
        assertEquals(RmSpace.None, RmChatTokens().messageMetaGap)
    }

    @Test
    fun richMediaDesignTokensKeepTouchTargetsAndRestrainedSurfaces() {
        assertTrue("触控区域不得小于 48dp", Rm42Design.controlMinTouchTarget >= 48.dp)
        assertTrue("滑轨应比滑块细", Rm42Design.sliderTrackHeight < Rm42Design.sliderThumbSize)
        assertTrue("滑块应小于 48dp 触控区但保持可见", Rm42Design.sliderThumbSize in 16.dp..24.dp)
        assertTrue("主结果最小高度应容纳大数字", Rm42Design.resultHeroMinHeight >= 64.dp)
        assertTrue("结果卡片使用统一柔和圆角", Rm42Design.resultCellRadius in 12.dp..18.dp)
    }
}
