package com.example.iloveyou

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import com.example.iloveyou.ui.components.MainTab
import com.example.iloveyou.viewmodel.SessionViewModel
import java.net.URL
import java.net.HttpURLConnection
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

// Run with backend/tests/emulator.py against a disposable local database.
class AccountFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val arguments = InstrumentationRegistry.getArguments()

    @Before fun optIn() {
        assumeTrue(arguments.getString("live") == "true")
    }

    private fun marker(name: String) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("step", name)
        })
    }

    private fun service(online: Boolean) {
        marker(if (online) "online" else "offline")
        ui.waitUntil(12000) {
            val reachable = runCatching {
                val c = URL("${BuildConfig.API_BASE}/health").openConnection()
                c.connectTimeout = 600
                c.readTimeout = 600
                c.getInputStream().use { it.read() }
            }.isSuccess
            reachable == online
        }
    }

    private fun await(text: String) {
        ui.waitUntil(12000) {
            ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitForIdle()
        check(ui.onAllNodesWithText(text).run {
            fetchSemanticsNodes().indices.any { get(it).isDisplayed() }
        }) { "Not visible: $text" }
    }

    private fun tap(text: String) {
        await(text)
        val action = if (text in listOf("我的", "同框", "点滴", "梅团", "梅园")) isSelectable() else hasClickAction()
        ui.onNode(hasText(text) and action).performClick()
        ui.waitForIdle()
    }

    private fun readYou(prompt: String) {
        ui.waitUntil(12000) { ui.onAllNodesWithTag("person1").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("person1").performClick()
        await(prompt)
        ui.onNodeWithContentDescription("关闭").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("关闭").fetchSemanticsNodes().isEmpty() }
    }

    private fun field(tag: String, value: String) {
        ui.onNodeWithTag(tag).performTextReplacement(value)
    }

    private fun submit() {
        Espresso.closeSoftKeyboard()
        ui.onNodeWithTag("submit").performScrollTo().performClick()
    }

    private fun form(name: String, register: Boolean = false, password: String = "1") {
        tap(if (register) "注册" else "登录")
        field("username", name)
        field("password", password)
        if (register) field("confirmation", password)
    }

    private fun selected(text: String) {
        await(text)
        ui.onNode(hasText(text) and isSelected()).assertIsDisplayed()
    }

    private fun rotate(landscape: Boolean) {
        val target = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        ui.runOnUiThread {
            ui.activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        ui.waitUntil(10000) { ui.activity.resources.configuration.orientation == target }
        ui.waitForIdle()
    }

    @Test fun registerAndRotate() {
        await("我爱你")
        marker("welcome")
        ui.onNodeWithText("进入体验").assertDoesNotExist()
        ui.onNodeWithText("梅园").assertDoesNotExist()
        tap("登录")
        Espresso.pressBack()
        form("小雨", true)
        field("confirmation", "2")
        submit()
        await("两次输入的密码不一致")
        marker("mismatch")
        field("confirmation", "1")
        Espresso.closeSoftKeyboard()
        Thread.sleep(500)
        ui.onNodeWithTag("submit").performScrollTo().performTouchInput { doubleClick() }
        selected("我的")
        marker("registered")
        rotate(true)
        selected("我的")
        for (label in listOf("同框", "梅团", "点滴", "梅园")) {
            tap(label)
            selected(label)
        }
        rotate(false)
        selected("梅园")
        marker("rotated")
        logoutToWelcome()
    }

    @Test fun relaunchAndRetry() {
        await("注册")
        form("小雨", true)
        submit()
        await("用户名已被使用")
        Espresso.pressBack()
        form("小雨", password = "2")
        submit()
        await("用户名或密码错误")
        field("password", "1")
        service(false)
        submit()
        await("无法连接服务，请检查网络后重试")
        service(true)
        submit()
        selected("我的")
        marker("retried")
        logoutToWelcome()
    }

    private fun openMenu() {
        ui.onNodeWithContentDescription("打开菜单").performClick()
        ui.waitForIdle()
        await("切换对象")
    }

    // A fresh instrumentation process now restores the previous regular account.
    // Cases that need to start at the cover must end the previous session explicitly.
    private fun logoutToWelcome() {
        openMenu()
        tap("退出登录")
        tap("确认退出")
        ui.waitUntil(12000) {
            ui.onAllNodes(hasText("登录") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitForIdle()
    }

    private fun back() {
        Espresso.pressBack()
        ui.waitForIdle()
    }

    @Test fun drawerAndAccounts() {
        form("小雨")
        submit()
        selected("我的")
        for (page in listOf("我的", "同框", "梅团", "点滴", "梅园")) {
            tap(page)
            openMenu()
            await("已登录 · 小雨")
            back()
            selected(page)
        }
        marker("menus")
        openMenu()
        tap("切换对象")
        selected("小林")
        marker("drawer")
        tap("理想中的自己")
        selected("梅园")
        await("理想中的自己")
        marker("plant")
        tap("同框")
        readYou("未来的我会过着怎样的生活？")
        openMenu()
        await("已登录 · 小雨")
        for (page in listOf("设置", "使用帮助", "新手指南")) {
            tap(page)
            await("关闭")
            back()
            await("退出登录")
        }
        marker("switched")
        tap("退出登录")
        tap("确认退出")
        await("注册")
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("注册") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        Espresso.pressBackUnconditionally()
        Thread.sleep(500)
        marker("exited")
    }

    @Test fun secondAccountOfflineExit() {
        await("注册")
        form("小月", true)
        submit()
        selected("我的")
        await("小月")
        tap("同框")
        readYou("你眼中的小林是个怎样的人？")
        openMenu()
        await("已登录 · 小月")
        tap("切换对象")
        selected("小林")
        marker("secondAccount")
        service(false)
        tap("退出登录")
        tap("确认退出")
        await("已在这台设备退出。网络未连接，服务器上的登录状态可能会保留到过期。")
        service(true)
        form("小月")
        submit()
        selected("我的")
        await("小月")
        marker("relogin")
        logoutToWelcome()
    }

    @Test fun changeAccountWithoutRestart() {
        form("小雨")
        submit()
        selected("我的")
        openMenu()
        ui.onRoot().performTouchInput { click(percentOffset(.94f, .5f)) }
        ui.waitForIdle()
        ui.onNodeWithText("退出登录").assertIsNotDisplayed()
        openMenu()
        ui.onRoot().performTouchInput {
            swipe(percentOffset(.65f, .45f), percentOffset(.02f, .45f), 250)
        }
        ui.waitForIdle()
        ui.onNodeWithText("退出登录").assertIsNotDisplayed()
        marker("scrimAndSwipe")
        tap("梅园")
        openMenu()
        tap("切换对象")
        tap("理想中的自己")
        selected("梅园")
        openMenu()
        tap("退出登录")
        tap("确认退出")
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("登录") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        form("小月")
        submit()
        selected("我的")
        await("小月")
        tap("同框")
        readYou("你眼中的小林是个怎样的人？")
        ui.onNodeWithText("已登录 · 小雨").assertDoesNotExist()
        marker("sameProcess")
        marker("expire")
        Thread.sleep(500)
        rotate(true)
        await("登录已失效，请重新登录")
        ui.onNodeWithText("梅园").assertDoesNotExist()
        marker("expired")
    }

    private fun visit() {
        tap("登录")
        tap("参观示例花园")
        selected("梅园")
        await("满庭芳")
    }

    private fun session() = ui.runOnIdle { ViewModelProvider(ui.activity)[SessionViewModel::class.java] }

    private fun idealId(model: SessionViewModel): Long {
        ui.waitUntil(12000) { model.items.any { it.kind == "ideal_self" } }
        return model.items.first { it.kind == "ideal_self" }.id
    }

    // emulator.py starts the following two cases as different processes, against one fixture DB.
    @Test fun prepareColdStart() {
        form("小杏", register = true)
        submit()
        selected("我的")
        val model = session()
        val rid = idealId(model)
        ui.runOnIdle {
            model.select(rid)
            model.typeChat(model.selectedId, "还没有发给梅团的话")
            model.tab = MainTab.Moments
        }
        tap("写文字")
        await("发布")
        ui.onNode(hasText("冲突") and hasAnyAncestor(isDialog())).performClick()
        field("momentBody", "刚才没有说完")
        field("momentNeed", "明天再聊一会儿")
        Espresso.closeSoftKeyboard()
        ui.waitUntil(12000) {
            ui.onAllNodesWithText("文字已存到本机", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // Leave the editor open. There is no user action to confirm saving or sending.
        ui.runOnUiThread { ui.activity.moveTaskToBack(true) }
        marker("unsent-drafts")
    }

    @Test fun resumeColdStart() {
        await("重试")
        ui.onNodeWithContentDescription("打开菜单").assertDoesNotExist()
        service(true)
        tap("重试")
        selected("点滴")
        val model = session()
        val rid = idealId(model)
        ui.waitUntil(12000) { model.selectedId == rid && model.chatDraft == "还没有发给梅团的话" }
        tap("梅团")
        val starter = "一等不到回复，我就开始胡思乱想"
        tap(starter)
        tap("保留草稿")
        ui.onNode(hasSetTextAction()).assertTextContains("还没有发给梅团的话")
        tap(starter)
        tap("替换")
        ui.onNode(hasSetTextAction()).assertTextContains(starter)
        tap("点滴")
        await("文字草稿 · 冲突")
        ui.onNodeWithTag("resumeMomentDraft").performClick()
        ui.onNodeWithTag("momentBody").assertTextContains("刚才没有说完")
        ui.onNodeWithTag("momentNeed").assertTextContains("明天再聊一会儿")
        ui.onNodeWithTag("momentPublish").performTouchInput { doubleClick() }
        await("补写和解")
        ui.onNodeWithTag("resumeMomentDraft").assertDoesNotExist()
        marker("restored-and-published-once")
        ui.onNodeWithTag("newMoment").performClick()
        await("发布")
        field("momentBody", "退出时应删除的草稿")
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("关闭编辑").performClick()
        tap("保留草稿")
        await("文字草稿 · 日常")
        ui.runOnIdle { model.select(model.items.first { it.id != rid }.id) }
        ui.waitUntil(12000) { model.garden != null && model.chatDraft.isEmpty() }
        await("写文字")
        ui.onNodeWithTag("resumeMomentDraft").assertDoesNotExist()
        logoutToWelcome()
        form("小杏")
        submit()
        selected("我的")
        val other = idealId(model)
        check(other == rid)
        ui.runOnIdle {
            model.select(other)
            model.tab = MainTab.Moments
        }
        await("补写和解")
        ui.onNodeWithTag("newMoment").performClick()
        await("发布")
        val input = ui.onNodeWithTag("momentBody").fetchSemanticsNode()
        check(input.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty())
        check(model.chatDraft.isEmpty())
        ui.onNodeWithContentDescription("关闭编辑").performClick()
        logoutToWelcome()
        marker("logout-clears-drafts")
    }

    private fun switchTo(name: String) {
        ui.onNodeWithContentDescription("切换关系").performClick()
        await("切换对象")
        tap(name)
        ui.waitForIdle()
    }

    @Test fun portraitAndChatSurviveSwitch() {
        visit()
        tap("我的")
        tap(" 编辑画像")
        val label = "擅长发现细节"
        ui.onAllNodes(hasSetTextAction())[2].performScrollTo().performTextReplacement(label)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("关闭").performScrollTo().performClick()
        tap("继续编辑")
        ui.onNodeWithText("保存画像").performScrollTo().performClick()
        ui.waitUntil(12000) { ui.onAllNodes(hasText(label) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        tap("梅团")
        val message = "一起走了很远的路，我很开心。"
        ui.onNode(hasSetTextAction()).performTextReplacement(message)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("发送").performClick()
        ui.waitUntil(18000) {
            ui.onAllNodes(hasText(message) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        switchTo("理想中的自己")
        await(message)
        tap("同框")
        await("未来的我")
        tap("我的")
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        tap("点滴")
        await("今天用十分钟写下自己的优点。原来承认自己做得好，也需要一点勇气。")
        marker("account-and-subject-split")
    }

    @Test fun writePolishResolveAndWater() {
        visit()
        tap("记一笔")
        await("发布")
        ui.onNode(hasText("冲突") and hasAnyAncestor(isDialog())).performClick()
        val thought = "本来约好吃饭却迟到了，我有点失落。"
        field("momentBody", thought)
        Espresso.closeSoftKeyboard()
        rotate(true)
        rotate(false)
        ui.onNodeWithTag("momentBody").assertTextContains(thought)
        tap("  AI 润色")
        await("采用")
        tap("采用")
        ui.onNodeWithTag("momentPublish").performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithTag("momentPublish").fetchSemanticsNodes().isEmpty() }
        await("补写和解")
        tap("梅园")
        await("2 苔")
        tap("浇水")
        await("已浇水")
        tap("点滴")
        await("补写和解")
        ui.onAllNodesWithText("补写和解")[0].performClick()
        await("后来，发生了什么？")
        val repair = "我们聊清了事情，也约好提前说一声。"
        ui.onNode(hasSetTextAction()).performTextReplacement(repair)
        Espresso.closeSoftKeyboard()
        // Another device updates this same conflict while the editor is still open.
        val model = session()
        val mid = ui.runOnIdle { model.garden!!.getJSONArray("moments").getJSONObject(0).getLong("id") }
        val newer = "已经说好下次提前发消息。"
        kotlinx.coroutines.runBlocking {
            model.gardenApi.post("moments/$mid/repair", JSONObject().put("repair", newer))
        }
        tap("保存和解")
        await("和解已在别处更新")
        await(newer)
        tap("继续编辑")
        ui.onNode(hasSetTextAction()).assertTextContains(repair)
        tap("保存和解")
        await(repair)
        tap("梅园")
        await("1 苔")
        await("已浇水")
        marker("repair-recalculated")
    }

    private fun api(path: String, token: String = "", body: JSONObject? = null): JSONObject {
        val conn = URL(BuildConfig.API_BASE + "/api/v1/" + path).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            if (token.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    @Test fun inviteAndRevoke() {
        visit()
        tap("共养")
        tap("生成邀请码")
        await("撤回邀请")
        val ticket = hasContentDescription("邀请码 ", substring = true)
        val original = ui.onNode(ticket).fetchSemanticsNode().config[
            androidx.compose.ui.semantics.SemanticsProperties.ContentDescription
        ].single()
        check(original.count { it.isDigit() } == 8)
        rotate(true)
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription(original).fetchSemanticsNodes().isNotEmpty() }
        rotate(false)
        ui.onNodeWithText("撤回邀请").performScrollTo().performClick()
        tap("取消")
        ui.onNodeWithText("撤回邀请").performScrollTo().performClick()
        tap("确认撤回")
        await("生成邀请码")
        ui.onNode(ticket).assertDoesNotExist()
        tap("输入邀请码")
        ui.onNode(hasSetTextAction()).performTextReplacement("123")
        ui.onNodeWithText("加入共养").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("12345678")
        ui.onNodeWithText("加入共养").assertIsEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("123456789")
        ui.onNode(hasSetTextAction()).assertTextContains("123456789")
        ui.onNodeWithText("加入共养").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("12345679")
        ui.onNodeWithText("加入共养").assertIsEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("1234567a")
        ui.onNodeWithText("加入共养").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("0000 0000")
        Espresso.closeSoftKeyboard()
        ui.onNodeWithText("加入共养").performScrollTo().performClick()
        tap("确认加入")
        await("邀请码无效或已过期，请让对方重新生成。")
    }

    @Test fun coTendWithAnotherUser() {
        val token = api("auth/register", body = JSONObject().put("username", "一枝梅").put("password", "1"))
            .getString("token")
        val rid = api("relationships", token).getJSONArray("items").getJSONObject(0).getLong("id")
        val code = api("link/$rid/invite", token, JSONObject()).getString("code")
        visit()
        tap("共养")
        await("生成邀请码")
        tap("输入邀请码")
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(code)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithText("加入共养").performScrollTo().performClick()
        tap("确认加入")
        await("与 一枝梅 共养")
        val pair = api("link/$rid", token).getLong("pair_id")
        val message = "花开了，我们去看吧"
        api("link/$rid/message", token, JSONObject().put("text", message).put("pair_id", pair))
        await(message)
        val reply = "好，周日见！"
        ui.onNode(hasSetTextAction()).performTextReplacement(reply)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("发送").performClick()
        ui.waitUntil(5000) {
            ui.onAllNodes(hasText(reply) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        check(api("link/$rid", token).getJSONArray("items").getJSONObject(1).getString("text") == reply)
        back()
        tap("浇水")
        await("已浇水")
        val peer = api("garden/$rid", token)
        check(peer.getJSONObject("tree").getInt("waters") == 1)
        check(peer.getJSONArray("moments").length() == 0)
        tap("共养")
        tap("解除共养")
        tap("解除并删除留言")
        await("生成邀请码")
        check(api("link/$rid", token).getJSONArray("items").length() == 0)
        marker("pair-message-water-leave")
    }
}
