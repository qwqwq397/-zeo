package com.example.iloveyou.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import com.example.iloveyou.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GardenSheet(
    title: String,
    close: () -> Unit,
    canDismiss: () -> Boolean = { true },
    content: @Composable ColumnScope.() -> Unit
) {
    val guard = rememberUpdatedState(canDismiss)
    // Keep the SheetState stable while the editor changes. A Back action can also
    // call onDismissRequest after a vetoed hide, so guard both paths.
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = remember { { next -> next != SheetValue.Hidden || guard.value() } }
    )
    fun dismiss() {
        if (guard.value()) close()
    }
    ModalBottomSheet(onDismissRequest = ::dismiss, sheetState = sheet,
        containerColor = Paper, shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = Ink, fontFamily = BrushFont, fontSize = 29.sp)
                IconButton(::dismiss) { Icon(Icons.Outlined.Close, "关闭") }
            }
            content()
        }
    }
}

@Composable
fun SheetInput(value: String, label: String, limit: Int, lines: Int = 1, enabled: Boolean = true, update: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= limit) update(it) }, Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp), minLines = lines, maxLines = if (lines == 1) 1 else 5,
        enabled = enabled, singleLine = lines == 1, label = { Text(label) })
}
