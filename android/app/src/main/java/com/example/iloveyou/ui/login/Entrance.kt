package com.example.iloveyou.ui.login

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.iloveyou.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Compose also applies the system duration scale to all tween and pager animations.
internal fun motionAllowed(reduce: Boolean) =
    !reduce && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())

@Composable
internal fun opening(motion: Boolean, duration: Int): Animatable<Float, AnimationVector1D> {
    // Save only whether the entrance has played, never credentials or a session.
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (motion && !played) 0f else 1f) }
    LaunchedEffect(motion) {
        played = true
        if (!motion) progress.snapTo(1f)
        else if (progress.value < 1f) progress.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
    }
    return progress
}

@Composable
internal fun GardenEntrance(motion: Boolean, content: @Composable () -> Unit) {
    val bloom = opening(motion, 510)
    Box(Modifier.fillMaxSize()) {
        content()
        // This overlay draws only the cover. The live garden receives touches immediately.
        val drawing by remember(bloom) { derivedStateOf { bloom.value < 1f } }
        if (drawing) {
            val outline = remember { Path() }
            Image(painterResource(R.drawable.plum_cover), null,
                Modifier.matchParentSize().graphicsLayer { alpha = .94f * (1f - bloom.value) }
                    .drawWithContent {
                        val t = bloom.value
                        val radius = hypot(size.width, size.height) * (.035f + .74f * t)
                        outline.reset()
                        for (i in 0 until 100) {
                            val angle = i * PI / 50
                            val reach = radius * (1.0 + .135 * cos(5 * angle + t * 1.6))
                            val x = size.width * .5f + (reach * sin(angle)).toFloat()
                            val y = size.height * .46f - (reach * cos(angle)).toFloat()
                            if (i == 0) outline.moveTo(x, y) else outline.lineTo(x, y)
                        }
                        outline.close()
                        clipPath(outline, ClipOp.Difference) { this@drawWithContent.drawContent() }
                    }, alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
        }
    }
}
