package com.example.iloveyou.ui.moments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.*
import com.example.iloveyou.data.repository.GardenApi
import com.example.iloveyou.ui.components.GardenSheet
import com.example.iloveyou.ui.components.SheetInput
import com.example.iloveyou.ui.theme.*
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class Look(val tone: Tone, val sticker: Sticker, val depth: Boolean, val from: String)

@Composable
internal fun PhotoWish(api: GardenApi, close: () -> Unit, apply: (Look) -> Unit) {
    var request by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    GardenSheet("一句话修图", close) {
        val focus = LocalFocusManager.current
        Text("说说你想要的色调、贴纸和景深。梅团只读这句话，照片在手机上处理。", color = Quiet, fontSize = 14.sp)
        SheetInput(request, "我想要…", 180, 2, !busy) { request = it }
        listOf("把我变成漫画里的小猫，要有立体感", "戴一副墨镜，来点复古暖胶片", "淡粉色调，戴一顶梅花花冠").forEach { sentence ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Milk)
                .clickable(enabled = !busy) { request = sentence; focus.clearFocus() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = Rose)
                Text(sentence, Modifier.padding(start = 10.dp), color = Ink, fontSize = 14.sp)
            }
        }
        if (error.isNotBlank()) Text(error, color = Rose)
        Button(onClick = {
            focus.clearFocus()
            busy = true
            error = ""
            scope.launch {
                try {
                    val response = api.post("photo-style", JSONObject().put("text", request.trim()))
                    apply(Look(Tone.valueOf(response.getString("tone")), Sticker.valueOf(response.getString("sticker")),
                        response.optBoolean("depth"), response.getString("source")))
                    close()
                } catch (e: Exception) {
                    error = e.messageForUser("暂时无法搭配，请试试手动选择")
                } finally { busy = false }
            }
        }, modifier = Modifier.fillMaxWidth().height(50.dp), enabled = !busy && request.isNotBlank()) {
            Text(if (busy) "梅团在挑选颜色…" else "试试这个效果")
        }
    }
}
