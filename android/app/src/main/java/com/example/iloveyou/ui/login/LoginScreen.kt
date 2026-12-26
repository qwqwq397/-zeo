package com.example.iloveyou.ui.login

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.example.iloveyou.BuildConfig
import com.example.iloveyou.R
import com.example.iloveyou.ui.components.*
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.*

@Composable
fun LoginScreen(page: Entry, model: SessionViewModel) {
    val form = page != Entry.Welcome
    val motion = !model.reduceMotion
    val reveal = remember { Animatable(if (form || !motion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reveal.value < 1f) reveal.animateTo(1f, tween(540))
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val wide = maxWidth > maxHeight
        val compact = maxHeight < 690.dp
        Image(painterResource(if (wide) R.drawable.valley else R.drawable.plum_cover), null,
            Modifier.matchParentSize().graphicsLayer {
                scaleX = 1f + (1f - reveal.value) * .045f
                scaleY = scaleX
                alpha = .7f + .3f * reveal.value
            }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        if (motion && model.breeze) FallingPetals(Modifier.matchParentSize())
        if (wide || form) Box(Modifier.matchParentSize().background(Paper.copy(if (wide) .69f else .27f)))
        else Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .27f to Color.Transparent, .4f to Paper.copy(.53f),
            .65f to Paper.copy(.36f), .82f to Color.Transparent)))
        val margin = when {
            wide -> 8.dp
            form -> (maxHeight * .14f).coerceAtMost(145.dp)
            compact -> maxHeight * .29f
            else -> maxHeight * .32f
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(top = margin, bottom = 24.dp).graphicsLayer {
                alpha = reveal.value
                translationY = (1f - reveal.value) * 20f * density
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            if (form) {
                Surface(Modifier.widthIn(max = 435.dp).fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(32.dp), color = Paper.copy(alpha = .97f),
                    border = BorderStroke(1.dp, Milk)) {
                    CredentialsForm(page == Entry.Register, model)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我爱你", color = Ink, fontFamily = BrushFont,
                        fontSize = if (compact) 54.sp else 64.sp, lineHeight = if (compact) 62.sp else 76.sp,
                        letterSpacing = 4.sp)
                    Text("梅\n间", color = Milk, fontFamily = BrushFont, fontSize = 16.sp, lineHeight = 17.sp,
                        modifier = Modifier.background(Rose, RoundedCornerShape(5.dp))
                            .padding(horizontal = 4.dp, vertical = 5.dp))
                }
                Text("把相爱的日子，养成一树花", Modifier.padding(horizontal = 20.dp), textAlign = TextAlign.Center,
                    fontSize = 15.sp, color = Ink, letterSpacing = 2.sp)
                Spacer(Modifier.height(if (compact) 18.dp else 30.dp))
                Row(Modifier.widthIn(max = 386.dp).fillMaxWidth().padding(horizontal = 26.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button({ model.show(Entry.Register) }, Modifier.weight(1f).heightIn(min = 52.dp), enabled = !model.busy) {
                        Text("注册", fontSize = 17.sp, letterSpacing = 3.sp)
                    }
                    OutlinedButton({ model.show(Entry.Login) }, Modifier.weight(1f).heightIn(min = 52.dp),
                        enabled = !model.busy, colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper.copy(.72f)),
                        border = BorderStroke(1.dp, Rose)) {
                        Text("登录", fontSize = 17.sp, letterSpacing = 3.sp)
                    }
                }
                if (BuildConfig.BUILD_TYPE == "beta") {
                    Spacer(Modifier.height(6.dp))
                    DemoButton(model.busy) { model.submit(demo = true) }
                }
                model.message?.let { Text(stringResource(it), Modifier.background(Paper, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp), color = Rose) }
            }
        }
    }
}

@Composable
private fun DemoButton(busy: Boolean, start: () -> Unit) {
    TextButton(start, enabled = !busy, colors = ButtonDefaults.textButtonColors(
        contentColor = Pine, containerColor = Paper.copy(.86f)
    )) {
        Icon(Icons.Outlined.LocalFlorist, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("参观示例花园")
    }
    Text(if (busy) "正在连接花园…" else "示例仅供体验，退出后无法找回", color = Ink, fontSize = 12.sp,
        lineHeight = 18.sp, textAlign = TextAlign.Center,
        modifier = Modifier.background(Paper.copy(.68f), CircleShape).padding(horizontal = 12.dp, vertical = 3.dp))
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
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.show(Entry.Welcome) }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回")
            }
            Text(if (register) "种下第一株梅" else "欢迎回来", Modifier.weight(1f),
                fontSize = 28.sp, lineHeight = 34.sp, fontFamily = BrushFont)
            if (model.reduceMotion) Image(painterResource(R.drawable.buddy), null, Modifier.size(42.dp))
            else PlumBuddy(Modifier.size(42.dp))
        }
        if (BuildConfig.BUILD_TYPE == "beta") {
            Text(if (register) "用户名 1～32 字，请使用 8～128 位独立测试密码。内测数据会上传到服务器，请勿填写真实私密内容。"
                else "请使用内测账号登录。内测数据会上传到服务器，请勿填写真实私密内容。",
                color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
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
        if ((BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "beta") && !register) {
            Column(Modifier.align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally) {
                DemoButton(model.busy) { start(true) }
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
