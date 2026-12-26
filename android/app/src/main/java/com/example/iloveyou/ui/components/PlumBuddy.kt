package com.example.iloveyou.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*
import kotlin.math.sin

@Composable
fun PlumBuddy(modifier: Modifier = Modifier) {
    val bob = rememberInfiniteTransition(label = "梅团")
    val air by bob.animateFloat(-1f, 1f, infiniteRepeatable(tween(1350), RepeatMode.Reverse), label = "飞翔")
    Image(painterResource(R.drawable.buddy), "梅团", modifier.graphicsLayer {
        translationY = air * 3.dp.toPx()
        rotationZ = 5f * air
    })
}

@Composable
fun FallingPetals(modifier: Modifier = Modifier) {
    val drift = rememberInfiniteTransition(label = "落梅")
    val tick by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "微风")
    Canvas(modifier) {
        repeat(18) { i ->
            val t = (tick * (1 + i % 2) + i * .173f) % 1f
            val x = size.width * ((i * .618f) % 1f + .08f * sin(t * 9f + i))
            val y = size.height * t
            val length = (4 + i % 6).dp.toPx()
            rotate(i * 43 + 540 * t, Offset(x,y)) {
                drawOval(Rose.copy(alpha = .22f + i%4 * .1f), Offset(x,y), Size(length * .64f, length))
            }
        }
    }
}
