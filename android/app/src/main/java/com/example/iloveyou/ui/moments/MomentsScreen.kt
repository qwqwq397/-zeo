package com.example.iloveyou.ui.moments

import androidx.compose.runtime.Composable
import com.example.iloveyou.data.mock.MockContent
import com.example.iloveyou.ui.components.TextSection

@Composable
fun MomentsScreen() {
    TextSection(MockContent.categories, MockContent.moment)
}
