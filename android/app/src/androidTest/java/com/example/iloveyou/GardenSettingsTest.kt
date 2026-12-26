package com.example.iloveyou

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.iloveyou.ui.components.InfoDialog
import com.example.iloveyou.ui.components.MainTab
import com.example.iloveyou.ui.theme.ILoveYouTheme
import com.example.iloveyou.viewmodel.SessionViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GardenSettingsTest {
    @get:Rule val ui = createComposeRule()

    // Redirect only the test model's preferences. Never modify a tester's actual settings.
    private val preferences = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("garden_settings_test", Context.MODE_PRIVATE)
    private val application = object : Application() {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = preferences
    }

    @Test fun switchesAndStartTabSurviveRecreationWithoutSavingCredentials() {
        preferences.edit().clear().apply()
        val model = SessionViewModel(application)
        model.edit("测试名字", "虚构测试密码")
        ui.setContent { ILoveYouTheme { InfoDialog(R.string.settings, model, {}, {}) } }
        ui.onNodeWithText("登录后的首页").performScrollTo().performClick()
        ui.onNodeWithText("点滴").performScrollTo().performClick()
        for (title in listOf("月下赏梅", "梅园微风与落花", "减少启动动效", "屏幕保护")) {
            ui.onNodeWithText(title).performScrollTo().performClick()
        }
        ui.runOnIdle {
            val restored = SessionViewModel(application)
            assertTrue(restored.night)
            assertFalse(restored.breeze)
            assertTrue(restored.reduceMotion)
            assertTrue(restored.protectScreen)
            assertEquals(MainTab.Moments, restored.startTab)
            assertTrue(restored.username.isEmpty())
            assertTrue(restored.password.isEmpty())
            assertEquals(setOf("night", "breeze", "reduceMotion", "protectScreen", "startTab"), preferences.all.keys)
            restored.chooseStartTab(null)
            assertNull(SessionViewModel(application).startTab)
        }
    }

    @Test fun searchHelpAndReturnToPrivacy() {
        val model = SessionViewModel(application)
        ui.setContent { ILoveYouTheme { InfoDialog(R.string.settings, model, {}, {}) } }
        ui.onNodeWithText("资料保存在哪里？").performScrollTo().performClick()
        ui.onNodeWithText("共养伙伴").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("使用帮助").performScrollTo().performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("邀请码")
        ui.onNodeWithText("邀请码为什么用不了？").performScrollTo().performClick()
        ui.onNodeWithText("怎么清空和梅团的对话？").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextReplacement("zzzz")
        ui.onNodeWithText("查看全部问题").performScrollTo().performClick()
        ui.onNodeWithText("需要先邀请对方吗？").performScrollTo().assertIsDisplayed()
    }

    @Test fun helpExpandsAndReopensGuide() {
        var guide = false
        val model = SessionViewModel(application)
        ui.setContent {
            ILoveYouTheme { InfoDialog(R.string.help, model, { guide = true }, {}) }
        }
        val question = ui.onNodeWithText("需要先邀请对方吗？")
        val answer = ui.onNodeWithText("一个人就可以开始", substring = true)
        answer.assertDoesNotExist()
        question.performScrollTo().performClick()
        answer.performScrollTo().assertIsDisplayed()
        question.performScrollTo().performClick()
        answer.assertDoesNotExist()
        ui.onNodeWithText("重看新手指南").performScrollTo().performClick()
        ui.runOnIdle { assertTrue(guide) }
    }
}
