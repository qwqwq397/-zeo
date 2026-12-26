package com.example.iloveyou.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.iloveyou.R
import com.example.iloveyou.ui.theme.*

// The enum names are stored in device preferences. Changing a label must preserve the chosen home page.
enum class MainTab(@field:StringRes val label: Int) {
    Me(R.string.me), You(R.string.you), Agent(R.string.agent),
    Moments(R.string.moments), Plant(R.string.plant)
}

@Composable
fun BottomBar(selected: MainTab, reduceMotion: Boolean = false, onSelect: (MainTab) -> Unit) {
    Column(Modifier.background(Milk).navigationBarsPadding()) {
        HorizontalDivider(color = Rule, thickness = .6.dp)
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 6.dp, vertical = 2.dp)) {
            MainTab.entries.forEach { tab ->
                val chosen = tab == selected
                val amount by animateFloatAsState(
                    if (chosen) 1f else 0f, if (reduceMotion) snap() else tween(185), label = "选中页"
                )
                val color = lerp(Quiet, Rose, amount)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .selectable(selected = chosen, role = Role.Tab) { onSelect(tab) }
                    .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(52.dp, 32.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width((32 + 20 * amount).dp).height(30.dp)
                            .background(Blush.copy(alpha = amount), RoundedCornerShape(16.dp)))
                        if (tab == MainTab.Agent) {
                            Image(painterResource(R.drawable.buddy), null, Modifier.size(32.dp)
                                .graphicsLayer { rotationZ = -8f * amount })
                        } else {
                            GardenMark(tab, color, amount)
                        }
                    }
                    Text(stringResource(tab.label), fontSize = 12.sp, lineHeight = 18.sp, color = color,
                        maxLines = 1, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

// A common 24-unit grid keeps the portrait, double portrait, notebook and plum bough optically aligned.
@Composable
internal fun GardenMark(tab: MainTab, tint: Color, selected: Float) {
    Canvas(Modifier.size(24.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            val pen = Stroke(width = 1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(path: Path.() -> Unit) = drawPath(Path().apply(path), tint, style = pen)
            fun ring(x: Float, y: Float, r: Float) = drawCircle(tint, r, Offset(x, y), style = pen)
            fun flower(x: Float, y: Float, r: Float) {
                val at = Offset(x, y)
                repeat(5) { petal ->
                    rotate(72f * petal, at) {
                        drawCircle(tint, .48f * r, Offset(x, y - .56f * r))
                    }
                }
                drawCircle(Milk, .21f * r, at)
            }
            when (tab) {
                MainTab.Me -> {
                    ring(11.6f, 7.5f, 4.4f)
                    line {
                        moveTo(18.8f, 17f)
                        cubicTo(16.4f, 12.2f, 7.7f, 11.8f, 4.4f, 17f)
                        cubicTo(2.1f, 20.6f, 5.6f, 21f, 8.6f, 21f)
                        lineTo(14.5f, 21f)
                    }
                    flower(18.8f, 19.2f, 2.65f)
                }
                MainTab.You -> {
                    ring(8f, 8.6f, 3.5f)
                    line {
                        moveTo(14.3f, 5.2f)
                        cubicTo(19f, 3.4f, 21.2f, 10.2f, 16.1f, 11.6f)
                        moveTo(2f, 19.5f)
                        cubicTo(2.1f, 12.6f, 14f, 12.6f, 14.2f, 19.5f)
                        close()
                        moveTo(16.3f, 14.1f)
                        cubicTo(19.4f, 14.2f, 21.9f, 16.2f, 22f, 19.5f)
                        lineTo(17.8f, 19.5f)
                    }
                }
                MainTab.Moments -> {
                    line {
                        moveTo(19f, 16.7f)
                        lineTo(6.5f, 16.7f)
                        cubicTo(3.6f, 16.7f, 3.6f, 21f, 6.5f, 21f)
                        lineTo(19.5f, 21f)
                        moveTo(4.4f, 18.7f)
                        lineTo(4.4f, 5.6f)
                        quadraticTo(4.4f, 3f, 7f, 3f)
                        lineTo(18f, 3f)
                        quadraticTo(19.6f, 3f, 19.6f, 4.5f)
                        lineTo(19.6f, 16.7f)
                        moveTo(8.4f, 3.3f)
                        lineTo(8.4f, 16.6f)
                    }
                    flower(14f, 9.5f, 2.9f)
                }
                MainTab.Plant -> {
                    line {
                        moveTo(3.2f, 21f)
                        quadraticTo(7f, 15.8f, 11.7f, 14.1f)
                        quadraticTo(15.1f, 12.6f, 16f, 8.7f)
                        moveTo(8f, 16f)
                        quadraticTo(9.4f, 11.9f, 7.3f, 9.7f)
                        moveTo(11.7f, 14.1f)
                        quadraticTo(15.1f, 15.5f, 18.5f, 14.3f)
                    }
                    flower(16.4f, 6.8f, 4.7f + .45f * selected)
                    flower(6.2f, 8.8f, 3.1f)
                    drawCircle(tint, 1.8f, Offset(19.6f, 14f))
                }
                MainTab.Agent -> Unit
            }
        }
    }
}
