package com.example.iloveyou.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.iloveyou.ui.MainScreen
import com.example.iloveyou.ui.login.LoginScreen
import kotlinx.serialization.Serializable

@Serializable
private data object Login : NavKey

@Serializable
private data object Main : NavKey

@Composable
fun AppNavigation() {
    val backStack = rememberNavBackStack(Login)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<Login> {
                LoginScreen(onEnter = {
                    if (backStack.lastOrNull() == Login) backStack.add(Main)
                })
            }
            entry<Main> { MainScreen() }
        }
    )
}
