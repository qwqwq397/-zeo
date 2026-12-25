package com.example.iloveyou.ui.you

import androidx.compose.runtime.Composable
import com.example.iloveyou.data.mock.MockContent
import com.example.iloveyou.ui.components.TextSection

@Composable
fun YouScreen() {
    TextSection(MockContent.portraitLabel, MockContent.portrait)
}
