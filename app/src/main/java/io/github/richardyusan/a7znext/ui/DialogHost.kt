package io.github.richardyusan.a7znext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.lang.APP_NAME
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.logic.AboutDialog
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.BenchmarkDialog
import io.github.richardyusan.a7znext.logic.BrowseDialog
import io.github.richardyusan.a7znext.logic.BusyDialog
import io.github.richardyusan.a7znext.logic.ChoiceDialog
import io.github.richardyusan.a7znext.logic.CompressDialog
import io.github.richardyusan.a7znext.logic.CompressOptionsDialog
import io.github.richardyusan.a7znext.logic.Dialog
import io.github.richardyusan.a7znext.logic.ExtractDialog
import io.github.richardyusan.a7znext.logic.HelpScreen
import io.github.richardyusan.a7znext.logic.HistoryDialog
import io.github.richardyusan.a7znext.logic.InputDialog
import io.github.richardyusan.a7znext.logic.LinkDialog
import io.github.richardyusan.a7znext.logic.MemoryDialog
import io.github.richardyusan.a7znext.logic.MessageDialog
import io.github.richardyusan.a7znext.logic.OptionsDialog
import io.github.richardyusan.a7znext.logic.OverwriteDialog
import io.github.richardyusan.a7znext.logic.PasswordDialog
import io.github.richardyusan.a7znext.logic.PermissionsDialog
import io.github.richardyusan.a7znext.logic.ProgressDialog
import io.github.richardyusan.a7znext.logic.PropertiesDialog
import io.github.richardyusan.a7znext.logic.Screen
import io.github.richardyusan.a7znext.logic.SplitDialog
import io.github.richardyusan.a7znext.logic.TempFilesDialog
import io.github.richardyusan.a7znext.logic.TextDialog
import io.github.richardyusan.a7znext.view.ImageViewer
import io.github.richardyusan.a7znext.view.Notepad

/** Dialogs are shown over the main window. The last dialog is on top. */
@Composable
fun DialogHost(app: App) {
    for (d in app.dialogs.toList()) if (!(d is ProgressDialog && d.operation.isInBackground)) key(d) { DialogWindow(app, d) }
}

@Composable
private fun DialogWindow(app: App, d: Dialog<*>) {
    BackHandler { d.back() }
    if (d is Screen) {
        Box(Modifier.fillMaxSize().background(look.window).pointerInput(Unit) { detectTapGestures { } }) { ScreenContent(app, d) }
        return
    }
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(140)) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = a.value }.background(Color.Black.copy(alpha = .5f)).pointerInput(Unit) { detectTapGestures { } }
            .systemBarsPadding().imePadding().padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.graphicsLayer { (0.96f + 0.04f * a.value).let { scaleX = it; scaleY = it } }) { DialogContent(app, d) }
    }
}

@Composable
private fun ScreenContent(app: App, d: Dialog<*>) = when (d) {
    is ImageViewer -> ImageViewerUi(app, d)
    is Notepad -> NotepadUi(app, d)
    is HelpScreen -> HelpUi(d)
    else -> {}
}

@Composable
private fun DialogContent(app: App, d: Dialog<*>) = when (d) {
    is MessageDialog -> MessageUi(d)
    is InputDialog -> InputUi(app, d)
    is PasswordDialog -> PasswordUi(app, d)
    is OverwriteDialog -> OverwriteUi(d)
    is MemoryDialog -> MemoryUi(d)
    is PropertiesDialog -> PropertiesUi(app, d)
    is HistoryDialog -> HistoryUi(d)
    is TextDialog -> TextUi(app, d)
    is ChoiceDialog -> ChoiceUi(d)
    is BrowseDialog -> BrowseUi(app, d)
    is LinkDialog -> LinkUi(app, d)
    is PermissionsDialog -> PermissionsUi(d)
    is SplitDialog -> SplitUi(app, d)
    is ExtractDialog -> ExtractUi(app, d)
    is CompressDialog -> CompressUi(app, d)
    is CompressOptionsDialog -> CompressOptionsUi(d)
    is ProgressDialog -> ProgressUi(app, d)
    is OptionsDialog -> OptionsUi(app, d)
    is BenchmarkDialog -> BenchmarkUi(app, d)
    is AboutDialog -> AboutUi(app, d)
    is TempFilesDialog -> TempFilesUi(app, d)
    is BusyDialog -> BusyUi(d)
    else -> {}
}

/** Window of dialog: title, content that can be scrolled, buttons */
@Composable
fun DialogFrame(
    title: String,
    onClose: (() -> Unit)?,
    maxWidth: Dp = 460.dp,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    scroll: Boolean = true,
    buttons: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val l = look
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val limit = maxHeight
        Column(
            Modifier.widthIn(max = maxWidth).fillMaxWidth().heightIn(max = limit).shadow(if (l.isDark) 0.dp else 12.dp, l.shape).clip(l.shape)
                .background(l.card).border(1.dp, l.border, l.shape).semantics { paneTitle = title },
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Icon(icon, null, Modifier.padding(end = 10.dp).size(26.dp), tint = iconTint)
                Text(
                    title, Modifier.weight(1f).padding(vertical = 10.dp).semantics { heading() }, color = l.text, fontSize = 17.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (onClose != null) SmallIconButton(Icons.Close, Lang[Ids.IDS_CLOSE], onClick = onClose)
            }
            Column(
                Modifier.weight(1f, false).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
            )
            if (buttons != null) Buttons(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = 2.dp)) { buttons() }
        }
    }
}

@Composable
fun OkCancel(onCancel: () -> Unit, okText: String = Lang[Ids.OK], enabled: Boolean = true, onOk: () -> Unit) {
    SimpleButton(Lang[Ids.CANCEL], onClick = onCancel)
    MainButton(okText, enabled = enabled, onClick = onOk)
}

@Composable
private fun BusyUi(d: BusyDialog) = DialogFrame(APP_NAME, null, 320.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(Modifier.size(28.dp), color = look.accent, strokeWidth = 3.dp)
        Label(d.text)
    }
}

/** Full screen window with title and back button */
@Composable
fun ScreenFrame(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val l = look
    Column(Modifier.fillMaxSize().background(l.window).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIconButton(Icons.Back, Lang[Ids.IDS_CLOSE], tint = l.text, onClick = onBack)
            Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), color = l.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            actions()
        }
        content()
    }
}

/** Click without visual effect */
@Composable
fun Modifier.plainClick(onClick: () -> Unit) = clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
