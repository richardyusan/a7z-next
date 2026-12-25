package io.github.richardyusan.a7znext.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.R
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.OpenMode
import io.github.richardyusan.a7znext.logic.clearClipboard
import io.github.richardyusan.a7znext.logic.copyTo
import io.github.richardyusan.a7znext.logic.create
import io.github.richardyusan.a7znext.logic.delete
import io.github.richardyusan.a7znext.logic.goUp
import io.github.richardyusan.a7znext.logic.openItem
import io.github.richardyusan.a7znext.logic.paste
import io.github.richardyusan.a7znext.logic.properties
import io.github.richardyusan.a7znext.logic.rename
import io.github.richardyusan.a7znext.logic.setClipboard
import kotlinx.coroutines.delay

/** Icon of the app without mask of launcher */
@Composable
fun AppLogo(size: Dp) = Box(Modifier.size(size).clip(androidx.compose.foundation.shape.RoundedCornerShape(size * .24f)), contentAlignment = Alignment.Center) {
    // the layers of adaptive icon are 108 dp, and the visible part is 72 dp
    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(size * 1.5f))
    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))
}


@Composable
fun MainScreen(app: App) {
    val l = look
    Box(Modifier.fillMaxSize().background(l.window)) {
        val error = app.startError
        if (error != null) Text(error, Modifier.align(Alignment.Center).padding(32.dp), color = l.text, textAlign = TextAlign.Center)
        else if (!app.isReady) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
            AppLogo(96.dp)
            CircularProgressIndicator(Modifier.size(28.dp), color = l.accent, strokeWidth = 3.dp)
        } else {
            FileManager(app)
            DialogHost(app)
        }
        app.toast?.let { Toast(it, Modifier.align(Alignment.BottomCenter)) { if (app.toast == it) app.toast = null } }
    }
}

@Composable
private fun FileManager(app: App) {
    val commands = remember(app) { Commands(app) { app.exitRequested = true } }
    val p = app.panel
    var lastBack by remember { mutableLongStateOf(0) }
    BackHandler {
        when {
            p.selectMode -> p.selectAll(false)
            p.isArc || !isTop(app, p.path) -> app.launch { app.goUp(p) }
            System.currentTimeMillis() - lastBack < 2500 -> app.exitRequested = true
            else -> { lastBack = System.currentTimeMillis(); app.toast = tr("Press Back again to exit") }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
        val wide = maxWidth > maxHeight && maxWidth >= 560.dp
        Column(Modifier.fillMaxSize()) {
            if (wide) Row(verticalAlignment = Alignment.CenterVertically) {
                MenuBar(app, commands, Modifier.weight(1f, false))
                Toolbar(app, commands, true, Modifier.weight(1f).padding(top = 4.dp))
            } else {
                MenuBar(app, commands, Modifier.fillMaxWidth())
                Toolbar(app, commands, false, Modifier.fillMaxWidth())
            }
            if (!app.settings.twoPanels) PanelView(app, app.panels[0], Modifier.weight(1f).fillMaxWidth().padding(bottom = 6.dp), commands)
            else if (wide) Row(Modifier.weight(1f).padding(bottom = 6.dp)) { for (x in app.panels) PanelView(app, x, Modifier.weight(1f), commands) }
            else for (x in app.panels) PanelView(app, x, Modifier.weight(1f).fillMaxWidth().padding(bottom = 6.dp), commands)
            BackgroundOperations(app)
            PasteBar(app)
        }
    }
}

/** The folder where the "Back" key leaves the app */
private fun isTop(app: App, path: String): Boolean {
    val s = path.trimEnd('/')
    return s.isEmpty() || app.places.any { it.level == 0 && it.path.trimEnd('/') == s }
}

@Composable
private fun MenuBar(app: App, c: Commands, modifier: Modifier) {
    val l = look
    Row(modifier.height(46.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AppLogo(30.dp)
        Row(Modifier.weight(1f, false).horizontalScroll(rememberScrollState()).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun menu(id: Int, items: () -> List<MenuItem?>) = Box {
                var open by remember { mutableStateOf(false) }
                Box(
                    Modifier.height(44.dp).clip(l.smallShape).background(if (open) l.selection else Color.Transparent).clickable(role = Role.Button) { open = true }.padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(Lang[id], color = l.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                PopupMenu(open, { open = false }, items)
            }
            menu(Ids.IDM_FILE, c::file)
            menu(Ids.IDM_EDIT, c::edit)
            menu(Ids.IDM_VIEW, c::view)
            menu(Ids.IDM_FAVORITES, c::favorites)
            menu(Ids.IDM_TOOLS, c::tools)
            menu(Ids.IDM_HELP, c::help)
        }
    }
}

@Composable
private fun Toolbar(app: App, c: Commands, compact: Boolean, modifier: Modifier) {
    val s = app.settings
    if (!s.archiveToolbar && !s.standardToolbar) return
    val l = look
    val list = ArrayList<Triple<Int, ImageVector, () -> Unit>>()
    if (s.archiveToolbar) {
        list += Triple(Ids.IDS_ADD, Icons.Add) { c.add() }
        list += Triple(Ids.IDS_EXTRACT, Icons.Extract) { c.extract() }
        list += Triple(Ids.IDS_TEST, Icons.Test) { c.test() }
    }
    if (s.standardToolbar) {
        list += Triple(Ids.IDS_BUTTON_COPY, Icons.Copy) { c.copy() }
        list += Triple(Ids.IDS_BUTTON_MOVE, Icons.Move) { c.move() }
        list += Triple(Ids.IDS_BUTTON_DELETE, Icons.Delete) { c.delete() }
        list += Triple(Ids.IDS_BUTTON_INFO, Icons.Info) { c.info() }
    }
    val large = s.largeButtons && !compact
    Row(
        modifier.padding(horizontal = 6.dp).padding(bottom = 4.dp).clip(l.shape).background(l.card).border(1.dp, l.border, l.shape).padding(2.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        for ((id, icon, action) in list) Column(
            Modifier.weight(1f).clip(l.smallShape).clickable(role = Role.Button, onClickLabel = Lang[id], onClick = action).padding(vertical = if (large) 6.dp else 3.dp).heightIn(min = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, if (s.buttonsText) null else Lang[id], Modifier.size(if (large) 36.dp else 26.dp), tint = Color.Unspecified)
            if (s.buttonsText) Text(Lang[id], color = l.text, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Files that were cut or copied */
@Composable
private fun PasteBar(app: App) {
    val clip = app.clipboard
    val l = look
    AnimatedVisibility(clip != null, enter = expandVertically(), exit = shrinkVertically()) {
        val c = clip ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 6.dp).clip(l.shape).background(l.selection).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (c.isMove) Icons.Move else Icons.Copy, null, Modifier.size(26.dp), tint = Color.Unspecified)
            Text(
                if (c.names.size == 1) c.names[0] else Lang.format(Ids.IDS_N_SELECTED_ITEMS, c.names.size), Modifier.weight(1f).padding(horizontal = 10.dp),
                color = l.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
            SmallIconButton(Icons.Close, Lang[Ids.CANCEL], size = 40.dp) { app.clearClipboard() }
            MainButton(tr("Paste")) { app.launch { app.paste(app.panel) } }
        }
    }
}

/** Operations that work in the background */
@Composable
private fun BackgroundOperations(app: App) {
    val l = look
    for (op in app.operations.toList()) if (op.isInBackground) Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 6.dp).clip(l.shape).background(l.card).border(1.dp, l.border, l.shape)
            .clickable { op.isInBackground = false }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text("${if (op.info.percent >= 0) "${op.info.percent}% " else ""}${op.title} ${op.info.titleName}", color = l.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val m = Modifier.fillMaxWidth().height(6.dp).clip(l.smallShape)
            if (op.info.fraction >= 0) LinearProgressIndicator({ op.info.fraction }, m, Color(0xFF12A52E), l.gridLine, gapSize = 0.dp, drawStopIndicator = {})
            else LinearProgressIndicator(m, Color(0xFF12A52E), l.gridLine, gapSize = 0.dp)
        }
        Icon(Icons.Eye, null, Modifier.size(22.dp), tint = l.dimText)
    }
}

@Composable
private fun Toast(text: String, modifier: Modifier, onEnd: () -> Unit) {
    LaunchedEffect(text) { delay(if (text.length > 60) 4000 else 2300); onEnd() }
    Text(
        text, modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 32.dp, vertical = 72.dp).widthIn(max = 480.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp)).background(Color(0xE6232530)).padding(horizontal = 20.dp, vertical = 12.dp),
        color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
    )
}

/** Keys of 7-Zip File Manager for hardware keyboards */
object Shortcuts {
    fun handle(app: App, e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN || !app.isReady || app.dialogs.isNotEmpty()) return false
        val p = app.panel
        val ctrl = e.isCtrlPressed
        val shift = e.isShiftPressed
        fun item(mode: OpenMode) = p.operated().singleOrNull()?.let { i -> app.launch { app.openItem(p, i, mode) } }
        when (e.keyCode) {
            KeyEvent.KEYCODE_F2 -> app.launch { app.rename(p) }
            KeyEvent.KEYCODE_F3 -> item(OpenMode.VIEW)
            KeyEvent.KEYCODE_F4 -> item(OpenMode.EDIT)
            KeyEvent.KEYCODE_F5 -> app.launch { app.copyTo(p, false) }
            KeyEvent.KEYCODE_F6 -> app.launch { app.copyTo(p, true) }
            KeyEvent.KEYCODE_F7 -> app.launch { app.create(p, true) }
            KeyEvent.KEYCODE_F9 -> app.setTwoPanels(!app.settings.twoPanels)
            KeyEvent.KEYCODE_FORWARD_DEL -> app.launch { app.delete(p) }
            KeyEvent.KEYCODE_DEL -> app.launch { app.goUp(p) }
            KeyEvent.KEYCODE_ENTER -> if (e.isAltPressed) app.launch { app.properties(p) } else item(if (shift) OpenMode.OUTSIDE else OpenMode.AUTO) ?: return false
            KeyEvent.KEYCODE_TAB -> if (app.settings.twoPanels) app.focusedIndex = 1 - app.focusedIndex else return false
            KeyEvent.KEYCODE_A -> if (ctrl) p.selectAll(true) else return false
            KeyEvent.KEYCODE_C -> if (ctrl) app.setClipboard(p, false) else return false
            KeyEvent.KEYCODE_X -> if (ctrl) app.setClipboard(p, true) else return false
            KeyEvent.KEYCODE_V -> if (ctrl) app.launch { app.paste(p) } else return false
            KeyEvent.KEYCODE_R -> if (ctrl) app.launch { p.refresh() } else return false
            KeyEvent.KEYCODE_N -> if (ctrl) app.launch { app.create(p, false) } else return false
            else -> return false
        }
        return true
    }
}
