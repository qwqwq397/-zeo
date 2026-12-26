package com.example.iloveyou

import android.os.Bundle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Only the isolated emulator with a disposable backend and a fictional demo garden. */
class PortraitFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun mark(label: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("step", label) })
    }
    private fun tap(match: SemanticsMatcher, label: String) {
        mark(label)
        val enabled = match and hasClickAction() and isEnabled()
        ui.waitUntil(15000) { ui.onAllNodes(enabled).fetchSemanticsNodes().isNotEmpty() }
        val node = ui.onAllNodes(enabled)[0]
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        ui.waitForIdle()
    }
    private fun click(text: String) = tap(hasText(text), text)
    private fun icon(text: String) = tap(hasContentDescription(text), text)
    private fun open() {
        assumeTrue(BuildConfig.APPLICATION_ID.endsWith(".isolated"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        click("登录")
        click("参观示例花园")
        tap(hasText("点滴") and isSelectable(), "点滴")
        icon("三维时光档案")
        click("选择照片体验")
        tap(hasText("梅花糕", substring = true), "示例照片")
    }
    @Test fun viewAndSwitch() {
        open()
        click("居中裁剪")
        click("恢复原图")
        click("顺时针转 90°")
        click("预览构图")
        click("继续调整")
        click("体验示例")
        click("准备示例")
        click(" 回正")
        click("选中构图")
        click("当日照片")
        click("示例模型")
        click(" 回正")
        click("保存到时间轴")
        click(" 回正")
        click("当日照片")
        click("示例模型")
        click(" 回正")
        icon("刷新档案")
        icon("删除档案")
        click("取消")
        icon("返回")
        icon("三维时光档案")
        click(" 回正")
        repeat(2) {
            click("选中构图")
            click("当日照片")
            click("示例模型")
            click(" 回正")
        }
        click("重新制作")
        click("居中裁剪")
        icon("返回")
        click(" 回正")
        click("选照片")
        mark("离开三维预览")
        ui.waitUntil(8000) { ui.onAllNodes(hasText("选择照片点滴")).fetchSemanticsNodes().isNotEmpty() }
    }
}
