package com.example.iloveyou.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*

enum class MainTab(@field:StringRes val label: Int, val icon: ImageVector) {
    Me(R.string.me, Icons.Outlined.Face),
    You(R.string.you, Icons.Outlined.FavoriteBorder),
    Agent(R.string.agent, Icons.Outlined.Forum),
    Moments(R.string.moments, Icons.Outlined.PhotoLibrary),
    Plant(R.string.plant, Icons.Outlined.LocalFlorist)
}

@Composable
fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    Column(Modifier.background(Milk).navigationBarsPadding()) {
        HorizontalDivider(color = Rule, thickness = .6.dp)
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 6.dp, vertical = 4.dp)) {
            MainTab.entries.forEach { tab ->
                val chosen = tab == selected
                val tint by animateColorAsState(if (chosen) Rose else Quiet, label="页面")
                Column(Modifier.weight(1f).clip(CircleShape)
                    .selectable(selected = chosen, role = Role.Tab) { onSelect(tab) }
                    .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(50.dp, 30.dp).background(if (chosen) Blush else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (tab == MainTab.Agent) PlumBuddy(Modifier.size(30.dp))
                        else Icon(tab.icon, null, Modifier.size(23.dp), tint = tint)
                    }
                    Text(stringResource(tab.label), fontSize = 12.sp, lineHeight = 18.sp, color = tint,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
