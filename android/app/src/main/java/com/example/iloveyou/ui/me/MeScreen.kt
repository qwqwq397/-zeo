package com.example.iloveyou.ui.me

import androidx.compose.runtime.Composable
import com.example.iloveyou.data.mock.MockContent
import com.example.iloveyou.ui.components.TextSection

@Composable
fun MeScreen() {
    TextSection(MockContent.feelingLabel, MockContent.feeling)
    TextSection(MockContent.needLabel, MockContent.need)
}
