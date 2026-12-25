package com.example.iloveyou.ui.plant

import androidx.compose.runtime.Composable
import com.example.iloveyou.data.mock.MockContent
import com.example.iloveyou.ui.components.TextSection

@Composable
fun PlantScreen() {
    TextSection(MockContent.plantLabel, MockContent.emptyPlant)
}
