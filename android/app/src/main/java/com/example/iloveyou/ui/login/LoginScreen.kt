package com.example.iloveyou.ui.login

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
    val checking = model.verifying && model.account == null
    val form = page != Entry.Welcome || checking
    val motion = motionAllowed(model.reduceMotion)
    val cover = opening(motion, 680)
    val depth by animateFloatAsState(if (form) 1f else 0f, tween(if (motion) 340 else 0), label = "墨色")
    val reveal = key(page, checking) { opening(motion && !checking, if (form) 270 else 460) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val wide = maxWidth > maxHeight
        val compact = maxHeight < 690.dp || maxWidth < 355.dp
        val titleSize = minOf(if (compact) 54f else 64f, maxWidth.value * .225f / LocalDensity.current.fontScale)
        Image(painterResource(if (wide) R.drawable.valley else R.drawable.plum_cover), null,
            Modifier.matchParentSize().graphicsLayer {
                scaleX = 1f + (1f - cover.value) * .055f + depth * .04f
                scaleY = scaleX
                alpha = .8f + .2f * cover.value
            }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        if (motion && model.breeze) FallingPetals(Modifier.matchParentSize())
        if (wide) Box(Modifier.matchParentSize().background(Paper.copy(.69f)))
        else Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .27f to Color.Transparent, .4f to Paper.copy(.53f),
            .65f to Paper.copy(.36f), .82f to Color.Transparent)))
        Box(Modifier.matchParentSize().graphicsLayer { alpha = depth }.background(Paper.copy(.22f)))
        val margin = when {
            wide -> 8.dp
            checking -> maxHeight * .28f
            form -> (maxHeight * (if (compact) .04f else .13f)).coerceAtMost(138.dp)
            compact -> maxHeight * .29f
            else -> maxHeight * .32f
        }
        val scroll = key(page, checking) { rememberScrollState() }
        LaunchedEffect(model.message, scroll) {
            if (model.message != null) {
                withFrameNanos { }
                scroll.scrollTo(scroll.maxValue)
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(scroll)
            .padding(top = margin, bottom = 24.dp).graphicsLayer {
                alpha = .34f + .66f * reveal.value
                translationY = (1f - reveal.value) * (if (form) 19f else 12f) * density
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            if (form) {
                Surface(Modifier.widthIn(max = 435.dp).fillMaxWidth().padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(32.dp), color = Paper.copy(alpha = .97f),
                    border = BorderStroke(1.dp, Milk)) {
                    if (checking) CheckingAccount(model, motion)
                    else CredentialsForm(page == Entry.Register, model)
                }
            } else {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("我爱你", color = Ink, fontFamily = BrushFont,
                        fontSize = titleSize.sp, lineHeight = (titleSize * 1.2f).sp,
                        letterSpacing = 4.sp)
                    Text("梅\n间", color = Milk, fontFamily = BrushFont, fontSize = 16.sp, lineHeight = 17.sp,
                        modifier = Modifier.graphicsLayer {
                            val stamp = ((reveal.value - .42f) / .58f).coerceIn(0f, 1f)
                            alpha = stamp
                            scaleX = 1f + (1f - stamp) * .42f
                            scaleY = scaleX
                            rotationZ = -4f - 12f * (1f - stamp)
                        }.background(Rose, RoundedCornerShape(5.dp))
                            .padding(horizontal = 4.dp, vertical = 5.dp))
                }
                Text("把相爱的日子，养成一树花", Modifier.padding(horizontal = 20.dp).graphicsLayer {
                    alpha = .45f + .55f * reveal.value
                }, textAlign = TextAlign.Center,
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
                model.message?.let { Notice(it) }
            }
        }
    }
}

@Composable
private fun Notice(id: Int) {
    Text(stringResource(id), Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        .background(Blush, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
        color = Rose, textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 21.sp)
}

@Composable
private fun CheckingAccount(model: SessionViewModel, motion: Boolean) {
    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (motion) PlumBuddy(Modifier.size(66.dp))
        else Image(painterResource(R.drawable.buddy), null, Modifier.size(66.dp))
        val error = model.message
        if (error == null) {
            Text("正在打开花园…", fontFamily = BrushFont, fontSize = 25.sp, lineHeight = 32.sp)
        } else {
            Notice(error)
            Button(onClick = model::verify) { Text(stringResource(R.string.retry)) }
        }
        if (error != null) {
            var confirm by remember { mutableStateOf(false) }
            TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.logout)) }
            if (confirm) AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("退出当前账号？") },
                text = { Text("会清除这台手机上的登录信息和未发送的文字草稿。已发布的内容仍在账号里。") },
                confirmButton = { TextButton(onClick = model::logout) { Text("确认退出") } },
                dismissButton = { TextButton({ confirm = false }) { Text("取消") } }
            )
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
    Text(if (busy) "正在连接…" else "示例花园退出后无法找回，请勿上传私密内容", color = Ink, fontSize = 12.sp,
        lineHeight = 18.sp, textAlign = TextAlign.Center,
        modifier = Modifier.background(Paper.copy(.68f), CircleShape).padding(horizontal = 12.dp, vertical = 3.dp))
}

@Composable
private fun CredentialsForm(register: Boolean, model: SessionViewModel) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var cardRevision by remember(register) { mutableIntStateOf(0) }
    // Only save the origin flag and picker key. Credentials live in the view model.
    var cardFilled by rememberSaveable(register) { mutableStateOf(false) }
    var edits by rememberSaveable(register) { mutableIntStateOf(0) }
    var isDemo by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) model.submit(isDemo) else model.permissionDenied()
    }
    fun start(demo: Boolean) {
        focus.clearFocus()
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
            if (!motionAllowed(model.reduceMotion)) Image(painterResource(R.drawable.buddy), null, Modifier.size(42.dp))
            else PlumBuddy(Modifier.size(42.dp))
        }
        if (BuildConfig.BUILD_TYPE == "beta") {
            if (register) Text("用户名 1～32 字，密码 8～128 位。请使用独立密码。",
                color = Ink, fontSize = 14.sp, lineHeight = 21.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(17.dp), tint = Pine)
                Spacer(Modifier.width(8.dp))
                Text("这台手机会记住登录状态。内容会同步到服务器，请勿上传敏感信息。", color = Pine, fontSize = 13.sp, lineHeight = 20.sp)
            }
        }
        if (!register && (BuildConfig.BUILD_TYPE == "beta" || BuildConfig.DEBUG)) {
            // Editing manually cancels a pending file read and clears any stale card warning.
            key(edits) {
                CardImport(!model.busy) { card ->
                    if (model.entry == Entry.Login && !model.busy && (card != null || cardFilled)) {
                        focus.clearFocus()
                        cardRevision++
                        cardFilled = card != null
                        model.edit(username = card?.username.orEmpty(), password = card?.password.orEmpty())
                    }
                }
            }
        }
        OutlinedTextField(
            value = model.username, onValueChange = {
                edits++
                model.edit(username = it, password = if (cardFilled) "" else model.password)
                cardFilled = false
            },
            label = { Text("用户名") }, shape = RoundedCornerShape(18.dp),
            enabled = !model.busy, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().testTag("username")
        )
        key(cardRevision) {
            SecretField(model.password, "密码", !model.busy, "password",
                if (register) null else ({ start(false) })) { edits++; cardFilled = false; model.edit(password = it) }
        }
        if (cardFilled) {
            Text("已填入体验卡，请核对用户名后登录。共享账号的修改会保留，体验后请退出。",
                color = Pine, fontSize = 13.sp, lineHeight = 20.sp)
        }
        if (register) SecretField(model.confirmation, "确认密码", !model.busy, "confirmation", { start(false) }) {
            model.edit(confirmation = it)
        }
        model.message?.let { Notice(it) }
        Button({ start(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("submit"), enabled = !model.busy) {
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
private fun SecretField(value: String, label: String, enabled: Boolean, tag: String, submit: (() -> Unit)?, change: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(tag),
        enabled = enabled, singleLine = true, shape = RoundedCornerShape(18.dp),
        label = { Text(label) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
            imeAction = if (submit == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit?.invoke() }),
        trailingIcon = {
            IconButton({ visible = !visible }) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    if (visible) "隐藏密码" else "显示密码")
            }
        })
}
