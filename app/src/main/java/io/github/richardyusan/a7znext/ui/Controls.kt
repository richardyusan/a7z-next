package io.github.richardyusan.a7znext.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.Combo

// Controls for dialogs. They are more compact than controls of Material, so the dialogs look as in 7-Zip,
// but all of them are large enough for touch.

val FIELD_HEIGHT = 44.dp
private val fieldText = 15.sp

@Composable
fun Label(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, maxLines: Int = 3) {
    Text(text, modifier.alpha(if (enabled) 1f else .45f), color = look.text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun FieldBox(
    modifier: Modifier, focused: Boolean = false, enabled: Boolean = true, onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit,
) {
    val l = look
    Row(
        modifier.heightIn(min = FIELD_HEIGHT).alpha(if (enabled) 1f else .45f).clip(l.smallShape).background(l.field)
            .border(if (focused) 2.dp else 1.dp, if (focused) l.focus else l.border, l.smallShape)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

/** Text field. [history] adds the arrow with list of values, as in combo box of Windows. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    history: List<String> = emptyList(),
    onHistory: ((String) -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    placeholder: String = "",
    selectTo: Int? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val l = look
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var state by remember { mutableStateOf(TextFieldValue(value, if (selectTo != null) TextRange(0, selectTo) else TextRange(value.length))) }
    if (state.text != value) state = TextFieldValue(value, TextRange(value.length))
    val isPassword = keyboard == KeyboardType.Password
    Box(modifier) {
        var open by remember { mutableStateOf(false) }
        FieldBox(Modifier.fillMaxWidth(), focused, enabled) {
            BasicTextField(
                state, { state = it; if (it.text != value) onChange(it.text) },
                Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                enabled = enabled, readOnly = readOnly, singleLine = singleLine, minLines = minLines,
                textStyle = TextStyle(color = l.text, fontSize = fieldText),
                cursorBrush = SolidColor(l.focus), interactionSource = source,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboard, imeAction = if (singleLine) (if (onDone != null) ImeAction.Done else ImeAction.Next) else ImeAction.Default,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = l.dimText, fontSize = fieldText, maxLines = 1)
                        inner()
                    }
                },
            )
            if (history.isNotEmpty()) SmallIconButton(Icons.ChevronDown, tr("History"), size = 40.dp) { open = true }
            trailing?.invoke(this)
        }
        if (history.isNotEmpty()) DropdownMenu(open, { open = false }) {
            for (h in history) MenuRow(h) { open = false; (onHistory ?: onChange)(h) }
        }
    }
}

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, show: Boolean, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null) =
    Field(value, onChange, modifier.fillMaxWidth(), keyboard = if (show) KeyboardType.Text else KeyboardType.Password, onDone = onDone)

/** Combo box with fixed list */
@Composable
fun ComboBox(items: List<String>, index: Int, modifier: Modifier = Modifier, enabled: Boolean = items.isNotEmpty(), name: String = "", onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FieldBox(Modifier.fillMaxWidth().semantics { if (name.isNotEmpty()) contentDescription = name }, open, enabled, { open = true }) {
            Text(
                items.getOrElse(index) { "" }, Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                color = look.text, fontSize = fieldText, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.ChevronDown, null, Modifier.padding(horizontal = 8.dp).size(18.dp), tint = look.dimText)
        }
        DropdownMenu(open, { open = false }, scrollState = remember(open) { ScrollState(0) }) {
            items.forEachIndexed { i, s -> MenuRow(s, checked = i == index) { open = false; onSelect(i) } }
        }
    }
}

@Composable
fun <T> ComboBox(combo: Combo<T>, modifier: Modifier = Modifier, name: String = "", onSelect: (Int) -> Unit) =
    ComboBox(combo.items.map { it.text }, combo.index, modifier, combo.items.size > 1, name, onSelect)

/** "Label:  [combo box]" */
@Composable
fun LabeledCombo(label: String, items: List<String>, index: Int, enabled: Boolean = items.size > 1, fieldWidth: Dp = 168.dp, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f).padding(end = 8.dp), enabled = enabled)
        ComboBox(items, index, Modifier.width(fieldWidth), enabled, label, onSelect)
    }
}

@Composable
fun CheckBox(text: String, checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(look.smallShape).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 40.dp).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, null, Modifier.padding(horizontal = 6.dp, vertical = 4.dp), enabled = enabled)
        Label(text, Modifier.weight(1f, false), enabled)
    }
}

@Composable
fun Radio(text: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onSelect: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(look.smallShape).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 40.dp).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null, Modifier.padding(horizontal = 6.dp, vertical = 4.dp), enabled = enabled)
        Label(text, Modifier.weight(1f, false), enabled)
    }
}

/** Group box of Windows: border with title */
@Composable
fun Group(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val l = look
    Box(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(top = 9.dp).border(1.dp, l.border, l.smallShape).padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
        )
        if (title.isNotEmpty()) Text(
            title, Modifier.padding(start = 14.dp).background(l.card).padding(horizontal = 6.dp),
            color = l.accent, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, modifier.sizeIn(minWidth = 88.dp, minHeight = 44.dp), enabled, look.smallShape,
        colors = ButtonDefaults.buttonColors(containerColor = look.accent, contentColor = look.onAccent),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun SimpleButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick, modifier.sizeIn(minWidth = 88.dp, minHeight = 44.dp), enabled, look.smallShape,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = look.text), border = BorderStroke(1.dp, look.border),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) { Text(text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Buttons are at the end of row. They wrap, if the text is long. */
@Composable
fun Buttons(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

@Composable
fun SmallIconButton(icon: ImageVector, name: String, modifier: Modifier = Modifier, size: Dp = 44.dp, tint: Color = look.dimText, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(look.smallShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = name, onClick = onClick)
            .semantics { contentDescription = name }.alpha(if (enabled) 1f else .35f),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(22.dp), tint = tint) }
}

@Composable
fun MenuRow(
    text: String, checked: Boolean? = null, icon: ImageVector? = null, tintIcon: Boolean = true, enabled: Boolean = true,
    level: Int = 0, trailing: ImageVector? = null, bold: Boolean = false, onClick: () -> Unit,
) {
    val l = look
    Row(
        Modifier.widthIn(min = 200.dp, max = 340.dp).fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 46.dp)
            .alpha(if (enabled) 1f else .4f).padding(start = (12 + level * 16).dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = if (tintIcon) l.dimText else Color.Unspecified)
        else if (checked != null) Box(Modifier.size(22.dp)) { if (checked) Icon(Icons.Check, null, Modifier.size(20.dp), tint = l.accent) }
        if (icon != null || checked != null) Spacer(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f), color = l.text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = if (bold || checked == true) FontWeight.SemiBold else null)
        if (trailing != null) Icon(trailing, null, Modifier.padding(start = 8.dp).size(18.dp), tint = l.dimText)
    }
}

/** Path or another long text: the user can scroll it */
@Composable
fun ScrollText(text: String, modifier: Modifier = Modifier, color: Color = look.text, size: Int = 14) {
    Text(text, modifier.horizontalScroll(remember(text) { ScrollState(Int.MAX_VALUE) }), color = color, fontSize = size.sp, maxLines = 1, softWrap = false)
}
