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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.example.iloveyou.data.repository.*
import com.example.iloveyou.ui.agent.*
import com.example.iloveyou.ui.components.*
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
    var info by remember { mutableStateOf<Int?>(null) }
    var choose by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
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
        if (person == null) adding = true else linking = true
    }
    LaunchedEffect(model.gardenError) {
        if (model.gardenError != null && model.garden != null) {
            if (snackbar.showSnackbar("更新失败", "重试") == SnackbarResult.ActionPerformed) model.refresh()
        }
    }
    ModalNavigationDrawer(drawerState = drawer,
        drawerContent = { AccountDrawer(model, close, { info = it }, ::connect) }) {
        Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopLine(model, open = { scope.launch { drawer.open() } }, choose = { choose = true })
            },
            bottomBar = { BottomBar(model.tab) {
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
                    person == null && !model.loading -> Button({ adding = true }, Modifier.align(Alignment.Center)) {
                        Text("添加一个你")
                    }
                    person == null || data == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else -> key(person.id) {
                        val notes = data.rows("moments")
                        when (model.tab) {
                            MainTab.You -> ProfilePage(model, person.name, person.id, person.kind == "ideal_self",
                                data.optJSONObject("you") ?: JSONObject())
                            MainTab.Moments -> MomentsScreen(model.gardenApi, person, notes, model::refresh,
                                writing, { writing = false }, highlight, { highlight = null })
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
    info?.let { InfoDialog(it, model) { info = null } }
    if (choose) GardenSheet("切换「你」", { choose = false }) {
        RelationshipOptions(model, { choose = false }, { choose = false; adding = true })
    }
    if (adding) AddPerson(model, { adding = false }, {})
    if (linking && person != null) LinkWindow(model.gardenApi, person) {
        linking = false
        model.refresh()
    }
}

@Composable
private fun TopLine(model: SessionViewModel, open: () -> Unit, choose: () -> Unit) {
    val tab = model.tab
    val title = when (tab) {
        MainTab.Me -> "我的画像"
        MainTab.You -> "我眼中的你"
        MainTab.Agent -> "梅团"
        MainTab.Moments -> "日常点滴"
        MainTab.Plant -> "梅园"
    }
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(open) { Icon(Icons.Outlined.Menu, "打开菜单", tint = Ink) }
        Text(title, fontFamily = BrushFont, fontSize = 26.sp, color = Ink)
        Spacer(Modifier.weight(1f))
        Row(Modifier.widthIn(max = 154.dp).clip(CircleShape).background(Blush).clickable { choose() }
            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FavoriteBorder, null, Modifier.size(15.dp), tint = Rose)
            Spacer(Modifier.width(6.dp))
            Text(model.selected?.name ?: "切换你", Modifier.weight(1f, fill = false), color = Rose,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, "切换关系", Modifier.size(17.dp), tint = Rose)
        }
    }
}
