package com.example.iloveyou.ui.me

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.ui.theme.*

@Composable
internal fun PortraitFrame(
    solo: Boolean, empty: Boolean, night: Boolean, name: String,
    left: Look, right: Look, leftTags: List<FrameTag>, rightTags: List<FrameTag>,
    litLeft: String?, litRight: String?, active: Boolean,
    details: (Boolean) -> Unit, dress: (Boolean) -> Unit, manage: (Boolean) -> Unit,
    story: (Boolean, FrameTag) -> Unit, practice: () -> Unit, add: () -> Unit
) {
    val sides = if (solo) listOf(false) else listOf(false, true)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(if (solo) 1.52f else 1.04f)
        .clip(RoundedCornerShape(26.dp))) {
        BloomScene(Modifier.fillMaxSize(), night)
        val h = maxHeight
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Bottom) {
            sides.forEach { second ->
                val look = if (second) right else left
                val who = if (second) name else "我"
                val linked = (if (second) rightTags else leftTags).find { it.id == look.propTagId }
                val short = look.style in listOf("chibi","emoji")
                val height = h * if (solo) .90f else .745f
                Box(Modifier.weight(1f).height(height), contentAlignment = Alignment.BottomCenter) {
                    if (empty && second) {
                        FilledTonalButton(add, Modifier.align(Alignment.Center)) { Text("添加一个你") }
                    } else {
                        CharacterArt(look, Modifier.fillMaxSize()
                            .semantics { contentDescription = if (solo) "查看我的自述" else "查看${who}的画像" }
                            .clickable { details(second) }
                            .graphicsLayer {
                                val zoom = if (solo) 1f else if (short) 1.19f else 1.09f
                                scaleX = zoom
                                scaleY = zoom
                                transformOrigin = TransformOrigin(.5f, 1f)
                            })
                        if (linked != null) {
                            val x = when (look.prop) { "book" -> -.16f; "coffee" -> .16f; else -> 0f }
                            val y = if (short) .29f else if (look.style == "manga") .465f else .407f
                            Box(Modifier.offset(x = height * x, y = 24.dp - height * y)
                                .size(48.dp).clip(CircleShape)
                                .semantics { contentDescription = "${who}的随身物，${linked.label}" }
                                .clickable { story(second, linked) })
                        }
                    }
                }
            }
        }
        if (active) {
            IconButton(practice, Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 8.dp)
                .background(Milk.copy(.9f), CircleShape)) {
                Icon(Icons.Outlined.LocalFlorist, "进行中的练习", tint = Rose)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        sides.forEach { second ->
            val n = if (second) 1 else 0
            val words = if (second) rightTags else leftTags
            val pinned = words.filter { it.pinned }.take(2)
            val lit = if (second) litRight else litLeft
            val tint = if (second) Mint else Blush
            val pen = if (second) Pine else Rose
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!(empty && second)) {
                    Row(Modifier.padding(top = 4.dp).shadow(2.dp, CircleShape)
                        .background(Milk, CircleShape), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (second) name else "我", Modifier.weight(1f, false).testTag("person$n")
                            .clickable { details(second) }.padding(start = 15.dp, end = 7.dp, top = 12.dp, bottom = 12.dp),
                            color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("换装", Modifier.testTag("dress$n").clickable { dress(second) }
                            .padding(end = 15.dp, start = 7.dp, top = 12.dp, bottom = 12.dp),
                            color = Rose, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        pinned.forEach { word ->
                            val litUp = word.id == lit
                            Text("#${word.label}", Modifier.clip(CircleShape)
                                .background(if (litUp) pen else tint)
                                .clickable { story(second, word) }.padding(horizontal = 9.dp, vertical = 10.dp),
                                color = if (litUp) Milk else pen, fontSize = 13.sp, lineHeight = 18.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (pinned.isEmpty() && !solo) {
                            Text(if (words.isEmpty()) "＋ 添加标签" else "选择常用标签",
                                Modifier.clip(CircleShape).background(tint).clickable { manage(second) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp), color = pen, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}
