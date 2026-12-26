package com.example.iloveyou

import android.os.Bundle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

// Only run with -e live true and a disposable development backend.
class FrameFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun node(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        ui.waitUntil(15_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        val result = ui.onNode(matcher)
        if (!result.isDisplayed()) result.performScrollTo()
        return result.assertIsDisplayed()
    }

    private fun tap(matcher: SemanticsMatcher) {
        node(matcher and hasClickAction() and isEnabled()).performClick()
        ui.waitForIdle()
    }

    private fun tap(label: String) = tap(hasText(label))

    private fun waitGone(matcher: SemanticsMatcher) {
        ui.waitUntil(15_000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
    }

    private fun step(value: String) {
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("step", value) })
        if (InstrumentationRegistry.getArguments().getString("capture") == "true") {
            Thread.sleep(900)
        }
    }

    private fun switchTo(name: String) {
        tap(hasContentDescription("切换关系"))
        val title = hasText("切换对象") and hasAnyAncestor(isDialog())
        node(title)
        tap(hasText(name) and hasAnyAncestor(isDialog()))
        waitGone(title)
    }

    @Test fun customTagAndConcurrentEditSurviveRetry() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        assumeTrue(BuildConfig.APPLICATION_ID.endsWith(".isolated"))
        tap("登录")
        tap("参观示例花园")
        node(hasText("梅园") and isSelected())
        tap(hasText("我的") and isSelectable())
        tap(hasTestTag("frameTags0"))
        tap("自己写")
        ui.onAllNodes(hasSetTextAction())[0].performTextReplacement("周日特调")
        ui.onAllNodes(hasSetTextAction())[1].performTextReplacement("只放半块糖")
        androidx.test.espresso.Espresso.closeSoftKeyboard()

        val api = ui.runOnIdle {
            androidx.lifecycle.ViewModelProvider(ui.activity)
                .get(com.example.iloveyou.viewmodel.SessionViewModel::class.java).gardenApi
        }
        kotlinx.coroutines.runBlocking {
            val state = api.get("profile-extras/0")
            state.put("base_revision", state.remove("revision"))
            state.getJSONArray("tags").getJSONObject(0).put("note", "另一台设备改过的注解")
            api.post("profile-extras/0", state)
        }
        tap("保存标签")
        node(hasText("这份画像刚被修改过"))
        tap("合并并保存")
        waitGone(hasContentDescription("关闭标签"))
        val saved = kotlinx.coroutines.runBlocking { api.get("profile-extras/0").getJSONArray("tags") }
        org.junit.Assert.assertEquals(3, saved.length())
        org.junit.Assert.assertEquals("另一台设备改过的注解", saved.getJSONObject(0).getString("note"))
        org.junit.Assert.assertEquals("只放半块糖", saved.getJSONObject(2).getString("note"))
        tap(hasTestTag("dress0"))
        tap("插画")
        step("offline")
        tap("保存造型")
        node(hasText("修改已保留"))
        step("online")
        // The emulator runner starts a fresh server process asynchronously.
        // Check the connection before tapping Retry, without replaying the write.
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(30_000) {
                while (true) {
                    try {
                        api.get("profile-extras/0")
                        break
                    } catch (_: java.io.IOException) {
                        kotlinx.coroutines.delay(200)
                    }
                }
            }
        }
        tap("重试")
        waitGone(hasContentDescription("关闭换装"))
        tap(hasText("同框") and isSelectable())
        tap("#说走就走")
        node(hasText("一人收藏了三条路线，一人最期待路口那条没走过的小巷。"))
        tap(hasContentDescription("关闭"))
        tap(hasTestTag("person1"))
        tap(hasTestTag("inspiration"))
        node(hasTestTag("inspiration") and isOn())
        tap("我的练习")
        tap("新建练习")
        node(hasSetTextAction()).performTextReplacement("耐心听完一个故事")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        tap("保存练习")
        tap("关联已有点滴")
        ui.onAllNodesWithText("关联")[0].performScrollTo().performClick()
        node(hasText("我的练习记录  ·  1 条点滴"))
        tap("解除关联")
        node(hasText("我的练习记录  ·  0 条点滴"))
        tap("我做到了")
        node(hasText("这次的目标，做到了。"))
    }

    @Test fun photoDetailsSurviveTwoPersonSave() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        assumeTrue(BuildConfig.APPLICATION_ID.endsWith(".isolated"))
        tap("登录")
        tap("参观示例花园")
        node(hasText("梅园") and isSelected())
        val (api, id) = ui.runOnIdle {
            val model = androidx.lifecycle.ViewModelProvider(ui.activity)
                .get(com.example.iloveyou.viewmodel.SessionViewModel::class.java)
            model.gardenApi to requireNotNull(model.selectedId)
        }
        val runner = InstrumentationRegistry.getInstrumentation()
        val photo = runner.context.assets.open("pair_portrait.jpg").use {
            requireNotNull(android.graphics.BitmapFactory.decodeStream(it))
        }
        val generated = try {
            kotlinx.coroutines.runBlocking {
                com.example.iloveyou.ui.me.makeSingleLook(runner.targetContext, photo,
                    com.example.iloveyou.ui.me.Look(top = 1)).look
            }
        } finally { photo.recycle() }
        val path = "profile-extras/$id"
        val session = com.example.iloveyou.ui.me.frameJson
        val initial = kotlinx.coroutines.runBlocking {
            val data = session.decodeFromString<com.example.iloveyou.ui.me.Extras>(api.get(path).toString())
            api.post("$path?look_version=2", data.copy(avatar = generated).request())
            api.get("profile-extras/0").getLong("revision")
        }
        tap(hasText("同框") and isSelectable())
        tap(hasTestTag("dress1"))
        tap("精细捏脸")
        tap(hasText("眼睛") and isSelectable())
        node(hasTestTag("fine_eyeGap")).performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(44f) }
        tap("用这个模样")
        tap("身形")
        tap("张开双臂")
        tap("穿搭")
        tap("画一枚衣纹")
        tap("梅花")
        tap("用这枚衣纹")
        tap("衣橱")
        tap("收进衣橱  ·  0/6")
        node(hasSetTextAction()).performTextReplacement("看花")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        tap("收好")
        tap("保存造型")
        waitGone(hasContentDescription("关闭换装"))
        val read = kotlinx.coroutines.runBlocking {
            org.junit.Assert.assertEquals(initial, api.get("profile-extras/0").getLong("revision"))
            session.decodeFromString<com.example.iloveyou.ui.me.Extras>(api.get(path).toString())
        }
        val persisted = requireNotNull(read.avatar)
        org.junit.Assert.assertEquals(2, persisted.pose)
        org.junit.Assert.assertEquals(44, persisted.fine?.eyeGap)
        org.junit.Assert.assertEquals(generated.locks, persisted.locks)
        org.junit.Assert.assertEquals(generated.skinRgb, persisted.skinRgb)
        val named = read.wardrobe.getValue("看花")
        org.junit.Assert.assertNull(named.locks)
        org.junit.Assert.assertNull(named.fine)
        org.junit.Assert.assertEquals(64, named.motif.length)
        org.junit.Assert.assertEquals(persisted.motif, named.motif)
        tap(hasText("我的") and isSelectable())
        node(hasTestTag("frameTags0"))
        tap(hasText("同框") and isSelectable())
        node(hasTestTag("dress1"))
        step("ab-pair")
    }

    @Test fun quizOutfitAndPair() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        tap("登录")
        tap("参观示例花园")
        node(hasText("梅园") and isSelected())
        tap(hasText("我的") and isSelectable())
        node(hasTestTag("frameTags0"))
        step("me")
        tap(hasTestTag("frameTags0"))
        tap("答两题")
        tap("相册里藏着什么")
        tap("热气腾腾的锅")
        tap("花瓣上的露珠")
        node(hasText("#细节捕手"))
        step("quiz-candidate")
        tap("像我")
        waitGone(hasContentDescription("关闭标签"))

        // The example already has two pinned tags. Confirm the saved third one in the editor.
        tap(hasTestTag("frameTags0"))
        node(hasText("#细节捕手") and hasAnyAncestor(isDialog()))
        tap(hasContentDescription("关闭标签"))
        tap(hasText("同框") and isSelectable())
        node(hasText("#攻略党"))
        node(hasTestTag("person1"))
        step("duo")

        tap(hasTestTag("dress1"))
        tap("漫画")
        tap("穿搭")
        tap("周末小憩")
        node(hasText("漫画") and isSelected())
        step("outfit-preview")
        tap("衣橱")
        tap("收进衣橱  ·  0/6")
        node(hasSetTextAction()).performTextReplacement("周末看花")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        tap("收好")
        node(hasText("周末看花"))
        tap("保存造型")
        waitGone(hasContentDescription("关闭换装"))

        switchTo("理想中的自己")
        node(hasText("#观察入微"))
        ui.onNodeWithText("#攻略党").assertDoesNotExist()
        step("ideal-duo")
        tap(hasTestTag("dress1"))
        tap("照着我捏")
        node(hasText("Q 版") and isSelected())
        tap("衣橱")
        node(hasText("收进衣橱  ·  0/6"))
        tap(hasContentDescription("关闭换装"))
        tap("放弃修改")
        switchTo("小林")
        node(hasText("#攻略党"))
        ui.onNodeWithText("#观察入微").assertDoesNotExist()
        tap(hasTestTag("dress1"))
        node(hasText("漫画") and isSelected())
        tap("衣橱")
        node(hasText("周末看花"))
        tap(hasContentDescription("关闭换装"))
        step("duo-mixed")
        tap(hasContentDescription("小林的随身物，出片担当"))
        node(hasText("我也想试试"))
        step("tag-story")
        tap("我也想试试")
        tap("保存练习")
        val start = "起点 1   ·   现在 1   ·   目标 2"
        node(hasText(start))
        node(hasText("下一步，试一次侧光"))
        step("practice")
        tap("去练习")
        node(hasTestTag("momentBody")).assertTextContains("顺光", substring = true)
        tap(hasTestTag("momentPublish"))
        waitGone(hasTestTag("momentBody"))
        node(hasText("我的练习记录  ·  1 条点滴"))
        node(hasText(start))
        tap(hasContentDescription("关闭"))
        tap(hasContentDescription("进行中的练习"))
        tap("给同一枝梅花找光")
        tap("我做到了")
        node(hasText("起点 1   ·   现在 2   ·   目标 2"))
        step("practice-done")
        tap("撤销一步")
        node(hasText(start))
        tap("暂停")
        tap("继续练习")
        tap(hasContentDescription("关闭"))
        tap("#扫街")
        node(hasText("你拍我看花，我拍你等光。"))
        step("interest")
        tap("写进点滴")
        node(hasTestTag("momentBody")).assertTextContains("你拍我看花，我拍你等光。")
    }
}
