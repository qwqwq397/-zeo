package com.example.iloveyou.ui.login

import android.content.ClipboardManager
import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.example.iloveyou.ui.theme.Pine
import com.example.iloveyou.ui.theme.Rose
import java.io.IOException
import kotlinx.coroutines.*

@Composable
internal fun CardImport(enabled: Boolean, onCard: (ExperienceCard?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val apply by rememberUpdatedState(onCard)
    fun fill(card: ExperienceCard?) {
        error = if (card == null) "请使用一张完整的梅间体验卡，或手动输入账号和密码。" else null
        apply(card)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            try {
                val card = withContext(Dispatchers.IO) {
                    if (uri.scheme != ContentResolver.SCHEME_CONTENT) null
                    else context.contentResolver.openInputStream(uri)?.use { ExperienceCard.read(it) }
                }
                fill(card)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                apply(null)
                error = "读取失败，请重新选取体验卡。"
            } catch (_: RuntimeException) {
                apply(null)
                error = "无法打开文件，请粘贴体验卡或手动填写。"
            } finally {
                reading = false
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                try {
                    picker.launch(arrayOf("text/plain"))
                } catch (_: RuntimeException) {
                    error = "无法选择文件，请粘贴体验卡或手动填写。"
                }
            }, enabled = enabled && !reading, modifier = Modifier.weight(1f)) {
                Text(if (reading) "正在读取…" else "打开体验卡", color = Pine)
            }
            TextButton(onClick = {
                val text = try {
                    context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        ?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text
                } catch (_: RuntimeException) { null }
                fill(ExperienceCard.parse(text))
            }, enabled = enabled && !reading, modifier = Modifier.weight(1f)) {
                Text("粘贴体验卡", color = Pine)
            }
        }
        error?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = Rose, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}
