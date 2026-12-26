package com.example.iloveyou.ui.me

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.example.iloveyou.ui.theme.*
import kotlin.math.abs
import kotlin.math.roundToInt

private val blankMotif = "0".repeat(64)
private val stitches = linkedMapOf(
    "梅花" to "00011000 00011000 11111111 11100111 00111100 01111110 01100110 00000000",
    "爱心" to "00000000 01100110 11111111 11111111 01111110 00111100 00011000 00000000",
    "星光" to "00010000 00010010 00111000 11111110 00111000 00010000 01010000 00000000"
)

@Composable
internal fun MotifStudio(initial: Look, close: () -> Unit, apply: (String) -> Unit) {
    val start = initial.motif.ifBlank { blankMotif }
    var history by rememberSaveable { mutableStateOf<List<String>>(listOf(start)) }
    var draft by remember { mutableStateOf<String?>(null) }
    val motif = draft ?: history.last()
    fun commit(next: String) {
        if (next != history.last()) history = history.takeLast(32) + next
        draft = null
    }
    StudioWindow("衣纹小样", "用这枚衣纹", motif != start, close,
        undo = {
            draft = null
            if (history.size > 1) history = history.dropLast(1)
        },
        apply = { apply(if ('1' in motif) motif else "") },
        preview = { modifier ->
            Box(modifier.clip(RoundedCornerShape(24.dp)).background(Mint)) {
                CharacterArt(initial.copy(motif = motif), Modifier.matchParentSize().padding(5.dp))
            }
        }
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                stitches.forEach { (label, pattern) ->
                    SuggestionChip({ commit(pattern.replace(" ", "")) }, { Text(label) })
                }
                TextButton({ commit(blankMotif) }, enabled = motif != blankMotif) { Text("清空") }
            }
            Text("点格子或拖动来画，从有颜色的格子起笔可以擦除。", color = Quiet,
                fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 8.dp))
            StitchGrid(motif, { draft = it }, ::commit)
        }
    }
}

internal fun stitchLine(motif: String, from: Int, to: Int, ink: Char): String {
    val marks = motif.toCharArray()
    val dx = to % 8 - from % 8
    val dy = to / 8 - from / 8
    val steps = maxOf(1, abs(dx), abs(dy))
    for (i in 0..steps) {
        val k = i.toFloat() / steps
        val x = from % 8 + (dx * k).roundToInt()
        val y = from / 8 + (dy * k).roundToInt()
        marks[y * 8 + x] = ink
    }
    return marks.concatToString()
}

@Composable
private fun StitchGrid(motif: String, preview: (String) -> Unit, commit: (String) -> Unit) {
    val active by rememberUpdatedState(motif)
    val complete by rememberUpdatedState(commit)
    val show by rememberUpdatedState(preview)
    Column(Modifier.widthIn(max = 308.dp).fillMaxWidth().aspectRatio(1f)
        .testTag("stitchGrid").clip(RoundedCornerShape(13.dp)).background(Rule)
        .pointerInput(Unit) {
            fun cell(at: Offset): Int {
                val col = (at.x * 8 / size.width).toInt().coerceIn(0,7)
                val row = (at.y * 8 / size.height).toInt().coerceIn(0,7)
                return row * 8 + col
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var last = cell(down.position)
                val ink = if (active[last] == '1') '0' else '1'
                var next = stitchLine(active, last, last, ink)
                show(next)
                while (true) {
                    val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    pointer.consume()
                    val pos = cell(pointer.position)
                    if (pos != last) {
                        next = stitchLine(next, last, pos, ink)
                        show(next)
                        last = pos
                    }
                    if (!pointer.pressed) break
                }
                complete(next)
            }
        }.padding(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(8) { y ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(8) { x ->
                    val i = y*8+x
                    val filled = motif[i] == '1'
                    Box(Modifier.fillMaxHeight().weight(1f).background(if (filled) Rose else Milk)
                        .semantics {
                            contentDescription = "第${y+1}行第${x+1}格"
                            stateDescription = if (filled) "已上色" else "空白"
                            onClick {
                                commit(stitchLine(motif, i, i, if (filled) '0' else '1'))
                                true
                            }
                        })
                }
            }
        }
    }
}
