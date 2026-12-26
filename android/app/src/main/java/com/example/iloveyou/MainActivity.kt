package com.example.iloveyou

import android.os.Bundle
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
        if (session.account != null) session.verify()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ILoveYouTheme {
                AppNavigation(session)
            }
        }
    }
}
