package com.example.iloveyou.navigation

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.ui.MainScreen
import com.example.iloveyou.ui.login.GardenEntrance
import com.example.iloveyou.ui.login.LoginScreen
import com.example.iloveyou.ui.login.WelcomeGuide
import com.example.iloveyou.ui.login.motionAllowed
import com.example.iloveyou.ui.theme.Paper
import com.example.iloveyou.viewmodel.Entry
import com.example.iloveyou.viewmodel.SessionViewModel

@Composable
fun AppNavigation(model: SessionViewModel) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("welcome", Context.MODE_PRIVATE) }
    var guide by rememberSaveable {
        mutableStateOf(!BuildConfig.DEBUG && BuildConfig.BUILD_TYPE != "pai" &&
            !preferences.getBoolean("read_v1", false))
    }
    val motion = motionAllowed(model.reduceMotion)
    val account = model.account
    Surface(Modifier.fillMaxSize(), color = Paper) {
        if (account != null) {
            // Never retain the old account UI through a logout or session expiry.
            key(account.id) { GardenEntrance(motion) { MainScreen(model) } }
        } else {
            Crossfade(guide, animationSpec = tween(if (motion) 240 else 0), label = "初见") { showing ->
                if (showing) WelcomeGuide(reduceMotion = !motion) {
                    preferences.edit().putBoolean("read_v1", true).apply()
                    guide = false
                } else {
                    BackHandler(enabled = model.entry != Entry.Welcome || model.verifying) {
                        if (model.verifying) model.logout() else model.show(Entry.Welcome)
                    }
                    LoginScreen(model.entry, model)
                }
            }
        }
    }
}
