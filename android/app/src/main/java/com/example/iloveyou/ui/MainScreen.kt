package com.example.iloveyou.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.iloveyou.ui.agent.AgentScreen
import com.example.iloveyou.ui.components.BottomBar
import com.example.iloveyou.ui.components.MainTab
import com.example.iloveyou.ui.me.MeScreen
import com.example.iloveyou.ui.moments.MomentsScreen
import com.example.iloveyou.ui.plant.PlantScreen
import com.example.iloveyou.ui.you.YouScreen

@Composable
fun MainScreen() {
    var current by rememberSaveable { mutableStateOf(MainTab.Me) }
    Scaffold(
        bottomBar = { BottomBar(selected = current, onSelect = { current = it }) }
    ) { insets ->
        key(current) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(insets)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Text(stringResource(current.label), style = MaterialTheme.typography.headlineLarge)
                when (current) {
                    MainTab.Me -> MeScreen()
                    MainTab.You -> YouScreen()
                    MainTab.Agent -> AgentScreen()
                    MainTab.Moments -> MomentsScreen()
                    MainTab.Plant -> PlantScreen()
                }
            }
        }
    }
}
