package com.example.iloveyou

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.iloveyou.navigation.AppNavigation
import com.example.iloveyou.ui.theme.ILoveYouTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ILoveYouTheme {
                AppNavigation()
            }
        }
    }
}
