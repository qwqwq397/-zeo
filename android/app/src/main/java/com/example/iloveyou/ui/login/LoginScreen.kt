package com.example.iloveyou.ui.login

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.ui.components.*
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.*

@Composable
fun LoginScreen(page: Entry, model: SessionViewModel) {
    val form = page != Entry.Welcome
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val wide = maxWidth > maxHeight
        Image(painterResource(R.drawable.plum_cover), null, Modifier.matchParentSize(),
            contentScale = if (wide) ContentScale.Crop else ContentScale.FillBounds,
            alignment = Alignment.TopCenter)
        FallingPetals(Modifier.matchParentSize())
        if (wide) Box(Modifier.matchParentSize().background(Paper.copy(alpha = .65f)))
        val margin = if (wide) 12.dp else maxHeight * (if (form) .19f else .362f)
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(top = margin, bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (form) {
                Surface(Modifier.widthIn(max = 435.dp).fillMaxWidth().padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(32.dp), color = Paper.copy(alpha = .97f)) {
                    CredentialsForm(page == Entry.Register, model)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我爱你", color = Ink, fontFamily = BrushFont, fontSize = 62.sp,
                        lineHeight = 76.sp, letterSpacing = 5.sp)
                    Text("梅\n间", color = Milk, fontFamily = BrushFont, fontSize = 15.sp, lineHeight = 16.sp,
                        modifier = Modifier.background(Rose, RoundedCornerShape(5.dp))
                            .padding(horizontal = 4.dp, vertical = 5.dp))
                }
                Text("把相爱的日子，养成一树花", fontSize = 15.sp, color = Ink, letterSpacing = 2.sp)
                Spacer(Modifier.height(if (wide) 18.dp else 36.dp))
                Row(Modifier.widthIn(max = 375.dp).fillMaxWidth().padding(horizontal = 26.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button({ model.show(Entry.Register) }, Modifier.weight(1f).height(52.dp), enabled = !model.busy) {
                        Text("注册", fontSize = 17.sp, letterSpacing = 3.sp)
                    }
                    OutlinedButton({ model.show(Entry.Login) }, Modifier.weight(1f).height(52.dp),
                        enabled = !model.busy, colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper.copy(.69f)),
                        border = BorderStroke(1.dp, Rose)) {
                        Text("登录", fontSize = 17.sp, letterSpacing = 3.sp)
                    }
                }
                model.message?.let { Text(stringResource(it), Modifier.padding(12.dp), color = Rose) }
            }
        }
    }
}

@Composable
private fun CredentialsForm(register: Boolean, model: SessionViewModel) {
    val context = LocalContext.current
    var isDemo by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) model.submit(isDemo) else model.permissionDenied()
    }
    fun start(demo: Boolean) {
        isDemo = demo
        if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) model.submit(demo) { permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
        else model.submit(demo)
    }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.show(Entry.Welcome) }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
            }
            Text(if (register) "种下第一株梅" else "欢迎回来", fontSize = 30.sp, fontFamily = BrushFont)
            Spacer(Modifier.weight(1f))
            PlumBuddy(Modifier.size(47.dp))
        }
        OutlinedTextField(
            value = model.username, onValueChange = { model.edit(username = it) },
            label = { Text("用户名") }, shape = RoundedCornerShape(18.dp),
            enabled = !model.busy, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("username")
        )
        SecretField(model.password, "密码", !model.busy, "password") { model.edit(password = it) }
        if (register) SecretField(model.confirmation, "确认密码", !model.busy, "confirmation") {
            model.edit(confirmation = it)
        }
        model.message?.let { Text(stringResource(it), color = Rose) }
        Button({ start(false) }, Modifier.fillMaxWidth().height(52.dp).testTag("submit"), enabled = !model.busy) {
            Text(if (model.busy) "请稍候…" else if (register) "注册" else "登录",
                fontSize = 17.sp, fontWeight = FontWeight.Medium)
        }
        if (BuildConfig.DEBUG && !register) {
            TextButton({ start(true) }, Modifier.align(Alignment.CenterHorizontally), enabled = !model.busy) {
                Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text("参观示例花园")
            }
        }
    }
}

@Composable
private fun SecretField(value: String, label: String, enabled: Boolean, tag: String, change: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(tag),
        enabled = enabled, singleLine = true, shape = RoundedCornerShape(18.dp),
        label = { Text(label) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton({ visible = !visible }) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (visible) "隐藏密码" else "显示密码")
            }
        })
}
