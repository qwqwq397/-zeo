package com.example.iloveyou.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.example.iloveyou.R
import com.example.iloveyou.ui.MainScreen
import com.example.iloveyou.ui.login.LoginScreen
import com.example.iloveyou.viewmodel.Entry
import com.example.iloveyou.viewmodel.SessionViewModel

@Composable
fun AppNavigation(model: SessionViewModel) {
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
        model.account != null -> MainScreen(model)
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
