package com.example.iloveyou.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.iloveyou.R

enum class MainTab(@field:StringRes val label: Int) {
    Me(R.string.me),
    You(R.string.you),
    Agent(R.string.agent),
    Moments(R.string.moments),
    Plant(R.string.plant)
}

@Composable
fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                )
                .padding(vertical = 8.dp)
                .selectableGroup()
        ) {
            MainTab.entries.forEach { tab ->
                TextTab(
                    label = stringResource(tab.label),
                    selected = selected == tab,
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(if (tab == MainTab.Moments) 1.25f else 1f)
                )
            }
        }
    }
}
