package com.example.iloveyou

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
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
        val action = if (text == "我") isSelectable() else hasClickAction()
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
        ui.onNodeWithText("植物").assertDoesNotExist()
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
        selected("我")
        marker("registered")
        rotate(true)
        selected("我")
        for (label in listOf("你", "智能体", "日常点滴", "植物")) {
            tap(label)
            selected(label)
        }
        rotate(false)
        selected("植物")
        marker("rotated")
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
        selected("我")
        marker("retried")
    }

    private fun openMenu() {
        ui.onNodeWithContentDescription("打开菜单").performClick()
        ui.waitForIdle()
        await("切换「你」")
    }

    private fun back() {
        Espresso.pressBack()
        ui.waitForIdle()
    }

    @Test fun drawerAndAccounts() {
        form("小雨")
        submit()
        selected("我")
        for (page in listOf("我", "你", "智能体", "日常点滴", "植物")) {
            tap(page)
            openMenu()
            await("已登录 · 小雨")
            back()
            selected(page)
        }
        marker("menus")
        openMenu()
        tap("切换「你」")
        selected("小林")
        marker("drawer")
        tap("理想中的自己")
        selected("植物")
        await("理想中的自己")
        marker("plant")
        tap("你")
        readYou("未来的我会过着怎样的生活？")
        openMenu()
        await("已登录 · 小雨")
        for (page in listOf("设置", "帮助文档", "教程")) {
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
        selected("我")
        await("小月")
        tap("你")
        readYou("你眼中的小林是个怎样的人？")
        openMenu()
        await("已登录 · 小月")
        tap("切换「你」")
        selected("小林")
        marker("secondAccount")
        service(false)
        tap("退出登录")
        tap("确认退出")
        await("已在本机退出，未能确认服务端会话是否已撤销。")
        service(true)
        form("小月")
        submit()
        selected("我")
        await("小月")
        marker("relogin")
    }

    @Test fun changeAccountWithoutRestart() {
        form("小雨")
        submit()
        selected("我")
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
        tap("植物")
        openMenu()
        tap("切换「你」")
        tap("理想中的自己")
        selected("植物")
        openMenu()
        tap("退出登录")
        tap("确认退出")
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("登录") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        form("小月")
        submit()
        selected("我")
        await("小月")
        tap("你")
        readYou("你眼中的小林是个怎样的人？")
        ui.onNodeWithText("已登录 · 小雨").assertDoesNotExist()
        marker("sameProcess")
        marker("expire")
        Thread.sleep(500)
        rotate(true)
        await("登录已失效，请重新登录")
        ui.onNodeWithText("植物").assertDoesNotExist()
        marker("expired")
    }

    private fun visit() {
        tap("登录")
        tap("参观示例花园")
        selected("植物")
        await("满庭芳")
    }

    private fun switchTo(name: String) {
        ui.onNodeWithContentDescription("切换关系").performClick()
        await("切换「你」")
        tap(name)
        ui.waitForIdle()
    }

    @Test fun portraitAndChatSurviveSwitch() {
        visit()
        tap("我")
        tap(" 编辑画像")
        val label = "擅长发现细节"
        ui.onAllNodes(hasSetTextAction())[2].performScrollTo().performTextReplacement(label)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("关闭").performScrollTo().performClick()
        tap("继续编辑")
        ui.onNodeWithText("保存画像").performScrollTo().performClick()
        ui.waitUntil(12000) { ui.onAllNodes(hasText(label) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        tap("智能体")
        val message = "一起走了很远的路，我很开心。"
        ui.onNode(hasSetTextAction()).performTextReplacement(message)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithContentDescription("发送").performClick()
        ui.waitUntil(18000) {
            ui.onAllNodes(hasText(message) and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        switchTo("理想中的自己")
        await(message)
        tap("你")
        await("未来的我")
        tap("我")
        ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        tap("日常点滴")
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
        tap("植物")
        await("2 苔")
        tap("浇水")
        await("已浇水")
        tap("日常点滴")
        await("补写和解")
        ui.onAllNodesWithText("补写和解")[0].performClick()
        await("后来，发生了什么？")
        val repair = "我们聊清了事情，也约好提前说一声。"
        ui.onNode(hasSetTextAction()).performTextReplacement(repair)
        Espresso.closeSoftKeyboard()
        tap("保存和解")
        await(repair)
        tap("植物")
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

    @Test fun coTendWithAnotherUser() {
        val token = api("auth/register", body = JSONObject().put("username", "一枝梅").put("password", "1"))
            .getString("token")
        val rid = api("relationships", token).getJSONArray("items").getJSONObject(0).getLong("id")
        val code = api("link/$rid/invite", token, JSONObject()).getString("code")
        visit()
        tap("共养")
        await("生成邀请码")
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(code)
        Espresso.closeSoftKeyboard()
        ui.onNodeWithText("加入共养").performScrollTo().performClick()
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
