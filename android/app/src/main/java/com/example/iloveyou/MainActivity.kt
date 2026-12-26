package com.example.iloveyou

import android.os.Bundle
import android.view.WindowManager
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.iloveyou.navigation.AppNavigation
import com.example.iloveyou.ui.theme.ILoveYouTheme
import com.example.iloveyou.viewmodel.SessionViewModel

class MainActivity : ComponentActivity() {
    private val session by viewModels<SessionViewModel>()

    override fun onStart() {
        super.onStart()
        if (session.account != null || session.verifying && session.message != null) session.verify()
    }

    override fun onPause() {
        session.flushDrafts()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        fun secureWindow(enabled: Boolean) {
            val flag = WindowManager.LayoutParams.FLAG_SECURE
            window.setFlags(if (enabled) flag else 0, flag)
        }
        secureWindow(session.protectScreen)
        setContent {
            val secure = session.protectScreen
            LaunchedEffect(secure) { secureWindow(secure) }
            ILoveYouTheme {
                AppNavigation(session)
            }
        }
    }
}
