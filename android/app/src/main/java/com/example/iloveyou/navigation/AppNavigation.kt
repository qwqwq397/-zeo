package com.example.iloveyou.navigation

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.ui.login.WelcomeGuide
import com.example.iloveyou.ui.theme.Paper
import com.example.iloveyou.ui.MainScreen
import com.example.iloveyou.ui.login.LoginScreen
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
    Surface(Modifier.fillMaxSize(), color = Paper) {
        Crossfade(guide, animationSpec = tween(if (model.reduceMotion) 0 else 280), label = "初见") { showing ->
            if (showing) WelcomeGuide(reduceMotion = model.reduceMotion) {
                preferences.edit().putBoolean("read_v1", true).apply()
                guide = false
            } else SessionContent(model)
        }
    }
}

@Composable
private fun SessionContent(model: SessionViewModel) {
    // Destroy the entire previous navigation tree on auth changes.
    when {
        model.verifying && model.account == null -> Surface {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                val error = model.message
                if (error == null) CircularProgressIndicator() else {
                    Text(stringResource(error))
                    Button(onClick = model::verify) { Text(stringResource(R.string.retry)) }
                    TextButton(onClick = model::logout) { Text(stringResource(R.string.logout)) }
                }
            }
        }
        model.account != null -> {
            val enter = remember { Animatable(if (model.reduceMotion) 1f else 0f) }
            LaunchedEffect(Unit) { enter.animateTo(1f, tween(320)) }
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 14f * density
            }) { MainScreen(model) }
        }
        else -> {
            val stack = listOf(Entry.Welcome, model.entry).distinct()
            NavDisplay(
                backStack = stack,
                onBack = { model.show(Entry.Welcome) },
                entryProvider = entryProvider {
                    entry<Entry> { page -> LoginScreen(page, model) }
                }
            )
        }
    }
}
