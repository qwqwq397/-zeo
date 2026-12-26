package com.example.iloveyou.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iloveyou.R
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.agent.*
import com.example.iloveyou.ui.components.*
import com.example.iloveyou.ui.login.WelcomeGuide
import com.example.iloveyou.ui.me.ProfilePage
import com.example.iloveyou.ui.moments.MomentsScreen
import com.example.iloveyou.ui.plant.PlantScreen
import com.example.iloveyou.ui.theme.*
import com.example.iloveyou.viewmodel.SessionViewModel
import java.io.IOException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun MainScreen(model: SessionViewModel) {
    val account = model.account ?: return
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var info by rememberSaveable { mutableStateOf<Int?>(null) }
    var guide by rememberSaveable { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var creatingForPair by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    var highlight by rememberSaveable { mutableStateOf<Long?>(null) }
    var discussion by rememberSaveable { mutableStateOf<String?>(null) }
    fun discuss(text: String) {
        if (model.chatDraft.isNotBlank()) discussion = text
        else {
            model.chatDraft = text
            model.tab = MainTab.Agent
        }
    }
    var writing by rememberSaveable { mutableStateOf(false) }
    val person = model.selected
    val close: () -> Unit = { scope.launch { drawer.close() } }
    fun connect() {
        close()
        if (person == null) {
            creatingForPair = true
            adding = true
        } else linking = true
    }
    LaunchedEffect(model.gardenError) {
        if (model.gardenError != null && model.garden != null) {
            if (snackbar.showSnackbar("暂时无法刷新，先看看已加载的内容", "重试") == SnackbarResult.ActionPerformed) model.refresh()
        }
    }
    ModalNavigationDrawer(drawerState = drawer,
        drawerContent = {
            AccountDrawer(model, close, {
                if (it == R.string.tutorial) guide = true else info = it
            }, ::connect)
        }) {
        Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopLine(model, open = { scope.launch { drawer.open() } }, choose = { choose = true })
            },
            bottomBar = { BottomBar(model.tab, model.reduceMotion) {
                if (it == MainTab.Plant) model.refresh()
                model.tab = it
            } }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets).imePadding()) {
                val data = model.garden
                val failure = model.gardenError ?: model.listError?.let { stringResource(it) }
                when {
                    model.tab == MainTab.Agent -> AgentScreen(model)
                    model.tab == MainTab.Me && model.myProfile != null -> {
                        ProfilePage(model, model.displayName, 0L, false, model.myProfile!!)
                    }
                    failure != null && data == null -> Column(Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(failure)
                        TextButton({ model.loadRelationships() }) { Text("重新加载") }
                    }
                    person == null && !model.loading && model.tab == MainTab.You && model.myProfile != null ->
                        ProfilePage(model, "", -1L, false, org.json.JSONObject()) { adding = true }
                    person == null && !model.loading && model.myProfile != null -> FirstTree { adding = true }
                    person == null || data == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else -> key(person.id) {
                        val notes = data.rows("moments")
                        when (model.tab) {
                            MainTab.You -> ProfilePage(model, person.name, person.id, person.kind == "ideal_self",
                                data.optJSONObject("you") ?: JSONObject())
                            MainTab.Moments -> MomentsScreen(model.gardenApi, person, notes, model::refresh,
                                writing, { writing = false }, highlight, { highlight = null },
                                persistDraft = !model.isDemo && model.canResume)
                            MainTab.Plant -> PlantScreen(person, model.gardenApi, data.getJSONObject("tree"), notes, onWater = {
                                scope.launch {
                                    val notice = try {
                                        val response = model.gardenApi.post("water/${person.id}")
                                        model.refresh()
                                        response.optString("message")
                                    } catch (e: IOException) { e.message ?: "浇水失败" }
                                    snackbar.showSnackbar(notice)
                                }
                            }, onWrite = {
                                writing = true
                                model.tab = MainTab.Moments
                            }, onMoments = { noteId ->
                                highlight = noteId
                                model.tab = MainTab.Moments
                            },
                                onCompanion = { model.tab = MainTab.Agent }, onLink = ::connect, onDiscuss = ::discuss,
                                night = model.night, breeze = model.breeze, switchNight = { model.night = !model.night })
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
    BackHandler(enabled = drawer.isOpen, onBack = close)
    discussion?.let { next ->
        AlertDialog(onDismissRequest = { discussion = null },
            title = { Text("替换梅团对话草稿？") },
            text = { Text("刚才输入的消息还没有发送。替换后可以继续修改这条心结。") },
            dismissButton = { TextButton({ discussion = null }) { Text("保留草稿") } },
            confirmButton = { TextButton({
                model.chatDraft = next
                discussion = null
                model.tab = MainTab.Agent
            }) { Text("替换") } })
    }
    info?.let { InfoDialog(it, model, showGuide = { guide = true }) { info = null } }
    if (guide) Dialog(
        onDismissRequest = { guide = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        PaperBars()
        WelcomeGuide(replay = true, reduceMotion = model.reduceMotion) { guide = false }
    }
    if (choose) GardenSheet("切换对象", { choose = false }) {
        RelationshipOptions(model, { choose = false }, { choose = false; adding = true })
    }
    if (adding) {
        val resumePair = creatingForPair
        AddPerson(model, close = {
            adding = false
            creatingForPair = false
        }, done = { if (resumePair) linking = true }, forPair = resumePair)
    }
    if (linking && person != null) LinkWindow(model.gardenApi, person) {
        linking = false
        model.refresh()
    }
}

@Composable
private fun FirstTree(add: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        Image(painterResource(R.drawable.buddy), null, Modifier.size(108.dp))
        Text("为谁种下第一株梅？", fontFamily = BrushFont, fontSize = 28.sp,
            lineHeight = 36.sp, textAlign = TextAlign.Center)
        Text("写下一个昵称，为在意的人或理想中的自己种一株梅。只有你发出共养邀请，对方才有机会加入。",
            Modifier.widthIn(max = 310.dp), color = Quiet, textAlign = TextAlign.Center)
        Button(add, Modifier.heightIn(min = 48.dp)) { Text("添加对象") }
    }
}

@Composable
private fun TopLine(model: SessionViewModel, open: () -> Unit, choose: () -> Unit) {
    val tab = model.tab
    val title = when (tab) {
        MainTab.Me -> "我的画像"
        MainTab.You -> "梅下同框"
        MainTab.Agent -> "梅团"
        MainTab.Moments -> "日常点滴"
        MainTab.Plant -> "梅园"
    }
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(open) { Icon(Icons.Outlined.Menu, "打开菜单", tint = Ink) }
        if (tab == MainTab.You) {
            Text("合", Modifier.background(Rose, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                .padding(horizontal = 5.dp, vertical = 2.dp), fontFamily = BrushFont, color = Milk, fontSize = 17.sp)
            Spacer(Modifier.width(7.dp))
        }
        Text(title, fontFamily = BrushFont, fontSize = 26.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Row(Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp)
            .clip(CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "切换对象") { choose() }
            .padding(vertical = 6.dp).clip(CircleShape).background(Blush)
            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (model.selected == null) Icons.Outlined.Add else Icons.Outlined.PersonOutline, null, Modifier.size(17.dp), tint = Rose)
            Spacer(Modifier.width(6.dp))
            Text(model.selected?.name ?: "切换对象", Modifier.weight(1f, fill = false), color = Rose,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, "切换关系", Modifier.size(17.dp), tint = Rose)
        }
    }
}
