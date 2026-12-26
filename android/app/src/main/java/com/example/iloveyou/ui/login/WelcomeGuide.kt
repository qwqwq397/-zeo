package com.example.iloveyou.ui.login

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iloveyou.R
import com.example.iloveyou.ui.plant.GardenMotion
import com.example.iloveyou.ui.plant.GardenPrint
import com.example.iloveyou.ui.plant.paintGarden
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class GuidePage(val chapter: String, val title: String, val body: String)
private val guide = listOf(
    GuidePage("初见", "先为一个人种一株梅",
        "点右上角「切换对象」里的「添加对象」，写下在意的人的名字，点「种下梅树」。你也可以为理想中的自己种一株。"),
    GuidePage("落笔", "把小事写成点滴",
        "先看右上角，确认写给谁。在「点滴」里写一句话，选「甜蜜」再发布。也可以配一张照片或一段短片。"),
    GuidePage("花信", "在花间，重温那一天",
        "在「梅园」轻触树上的亮光，就能回看点滴。现在碰一碰上面的梅树，读读刚才写下的那句话。")
)

@Composable
fun WelcomeGuide(replay: Boolean = false, reduceMotion: Boolean = false, onFinish: () -> Unit) {
    val motion = motionAllowed(reduceMotion)
    val entry = opening(motion, 560)
    val pager = rememberPagerState { guide.size }
    val scope = rememberCoroutineScope()
    fun turn(page: Int) {
        scope.launch {
            if (!motion) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = tween(350))
        }
    }
    BackHandler {
        if (pager.currentPage > 0) turn(pager.currentPage - 1) else onFinish()
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val compact = maxHeight < 690.dp || maxWidth < 355.dp
        val illustration = (maxHeight * (if (compact) .36f else .455f))
            .coerceIn(145.dp, minOf(maxWidth * 1.04f, 460.dp).coerceAtLeast(145.dp))
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top) { index ->
                val step = guide[index]
                var opened by rememberSaveable { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(illustration).clipToBounds().graphicsLayer {
                        if (motion) {
                            val offset = pager.currentPage - index + pager.currentPageOffsetFraction
                            translationX = offset * size.width * .15f
                            scaleX = 1f + (1f - entry.value) * .055f
                            scaleY = scaleX
                        }
                    }) {
                        when (index) {
                            0 -> Image(painterResource(R.drawable.plum_cover), null,
                                Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            1 -> {
                                Image(painterResource(R.drawable.valley), null,
                                    Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = Alignment.CenterStart)
                                Image(painterResource(R.drawable.buddy), null,
                                    Modifier.align(Alignment.Center).size(illustration * .38f).graphicsLayer {
                                        val distance = if (motion) pager.currentPage - index + pager.currentPageOffsetFraction else 0f
                                        rotationZ = -9f - 12f * distance
                                        translationY = distance * size.height * -.20f
                                    })
                            }
                            else -> FirstTree(!motion) { opened = !opened }
                        }
                        Box(Modifier.fillMaxWidth().fillMaxHeight(.24f).align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Paper))))
                    }
                    Column(Modifier.widthIn(max = 470.dp).fillMaxWidth()
                        .padding(horizontal = if (compact) 22.dp else 30.dp, vertical = 12.dp)
                        .graphicsLayer {
                            alpha = .42f + .58f * entry.value
                            translationY = (1f - entry.value) * 16f * density
                        },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("第${"一二三"[index]}章  ·  ${step.chapter}", color = Rose, fontSize = 14.sp,
                            letterSpacing = 2.sp, textAlign = TextAlign.Center)
                        Text(step.title, Modifier.padding(vertical = 14.dp).semantics { heading() },
                            fontFamily = BrushFont, fontSize = if (compact) 27.sp else 32.sp, lineHeight = if (compact) 34.sp else 40.sp,
                            color = Ink, textAlign = TextAlign.Center)
                        Text(step.body, color = Ink, fontSize = 16.sp, lineHeight = 27.sp, textAlign = TextAlign.Start)
                        Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
                        when {
                            index == 0 -> Text("添加后不会通知对方，点滴不会自动分享。", color = Pine, fontSize = 14.sp)
                            index == 1 || opened -> Text("“下雨了，你悄悄把伞往我这边挪了挪。”",
                                color = Rose, fontFamily = BrushFont, fontSize = 22.sp, lineHeight = 30.sp)
                            else -> TextButton({ opened = true }) { Text("读一篇示例点滴") }
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 490.dp).fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (pager.currentPage > 0) IconButton({ turn(pager.currentPage - 1) },
                    enabled = !pager.isScrollInProgress) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "上一步", tint = Ink)
                }
                repeat(guide.size) { index ->
                    val current = index == pager.currentPage
                    Spacer(Modifier.padding(horizontal = 3.dp).size(if (current) 22.dp else 7.dp, 7.dp)
                        .background(if (current) Rose else Rule, CircleShape))
                }
                Spacer(Modifier.weight(1f))
                val last = pager.currentPage == guide.lastIndex
                Button({
                    if (last) onFinish() else turn(pager.currentPage + 1)
                }, Modifier.heightIn(min = 52.dp), enabled = !pager.isScrollInProgress,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(if (!last) "下一步" else if (replay) "完成" else "进入梅间", fontSize = 16.sp)
                    if (!last) {
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(19.dp))
                    }
                }
            }
        }
        TextButton(onFinish, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
            colors = ButtonDefaults.textButtonColors(containerColor = Paper.copy(.93f), contentColor = Ink)) {
            Text(if (replay) "关闭" else "跳过")
        }
    }
}

// A local preview uses the real painter, without creating a server-side garden.
@Composable
private fun FirstTree(reduceMotion: Boolean, read: () -> Unit) {
    val art by produceState<GardenPrint?>(null) {
        value = withContext(Dispatchers.Default) { paintGarden(800, false, 88, 42, 18, 0, 12L) }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        art?.let { print ->
            GardenMotion(print, false, 5, 0, Modifier.fillMaxSize().wrapContentSize(Alignment.Center)
                .aspectRatio(400f / 418f).clearAndSetSemantics { }, !reduceMotion) { _, _ -> read() }
            Box(Modifier.matchParentSize().semantics { contentDescription = "开花的梅树" }
                .clickable(onClickLabel = "读示例点滴", onClick = read))
        }
    }
}
