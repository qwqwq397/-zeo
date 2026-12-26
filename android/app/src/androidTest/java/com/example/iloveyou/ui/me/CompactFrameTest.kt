package com.example.iloveyou.ui.me

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.*
import androidx.test.platform.app.InstrumentationRegistry
import com.example.iloveyou.ui.theme.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CompactFrameTest {
    @get:Rule val ui = createComposeRule()

    @Test fun compactNightAndMissingPerson() {
        val empty = mutableStateOf(true)
        var clicked = ""
        ui.setContent {
            ILoveYouTheme {
                Box(Modifier.fillMaxSize().background(Paper), contentAlignment = Alignment.Center) {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, if (empty.value) 1f else 1.6f)) {
                        Column(Modifier.width(320.dp).heightIn(max = 550.dp).verticalScroll(rememberScrollState())) {
                            PortraitFrame(
                                solo = false, empty = empty.value, night = !empty.value,
                                name = "一个很长很长的昵称", left = Look(style = "emoji", heightStep = 1),
                                right = Look(style = "manga", heightStep = 5, widthStep = 5),
                                leftTags = listOf(FrameTag("a", "扫街", pinned = true)),
                                rightTags = listOf(FrameTag("b", "周末路过三座山", pinned = true)),
                                litLeft = null, litRight = null, active = !empty.value,
                                details = { clicked = "person$it" }, dress = { clicked = "dress$it" },
                                manage = {}, story = { _, tag -> clicked = tag.id },
                                practice = { clicked = "practice" }, add = { empty.value = false }
                            )
                        }
                    }
                }
            }
        }
        ui.onNodeWithTag("person0").assertIsDisplayed()
        ui.onNodeWithTag("person1").assertDoesNotExist()
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply { putString("step","empty-pair") })
        if (InstrumentationRegistry.getArguments().getString("capture") == "true") Thread.sleep(900)
        ui.onNodeWithText("添加一个你").performClick()
        ui.onNodeWithTag("person1").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("persontrue", clicked)
        ui.onNodeWithTag("dress1").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("dresstrue", clicked)
        ui.onNodeWithText("#周末路过三座山").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("b", clicked)
        ui.onNodeWithContentDescription("进行中的练习").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("practice", clicked)
    }
}
