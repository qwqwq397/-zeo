package com.example.iloveyou.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.iloveyou.R
import com.example.iloveyou.ui.components.TextTab

@Composable
fun LoginScreen(onEnter: () -> Unit) {
    var registering by rememberSaveable { mutableStateOf(false) }
    val login = stringResource(R.string.login)
    val register = stringResource(R.string.register)

    Scaffold { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically)
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall)
            Column(
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(if (registering) register else login, style = MaterialTheme.typography.titleLarge)
                Row(Modifier.selectableGroup()) {
                    TextTab(login, !registering, { registering = false }, Modifier.weight(1f))
                    TextTab(register, registering, { registering = true }, Modifier.weight(1f))
                }
                Button(onClick = onEnter, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.enter))
                }
            }
        }
    }
}
