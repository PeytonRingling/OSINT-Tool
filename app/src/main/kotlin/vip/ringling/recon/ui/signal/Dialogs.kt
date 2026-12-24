package vip.ringling.recon.ui.signal

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

/** The app's dialog: Material's behaviour with the serif title, the panel colour and a hairline edge. */
@Composable
fun SignalAlert(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val sig = ReconTheme.signal
    AlertDialog(
        onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier.border(1.dp, sig.line, DialogShape), dismissButton = dismissButton,
        title = title?.let { { ProvideTextStyle(dialogTitle, it) } },
        text = text, shape = DialogShape, containerColor = sig.panel, titleContentColor = sig.text, textContentColor = sig.text, tonalElevation = 0.dp, properties = properties,
    )
}

/** A dialog that asks for something: rises above the keyboard and scrolls when it has to. [content] is a [FormBody]. */
@Composable
fun FormDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val sig = ReconTheme.signal
    Dialog(onDismissRequest = onDismiss) {
        Surface(Modifier.fillMaxWidth().imePadding().border(1.dp, sig.line, DialogShape), shape = DialogShape, color = sig.panel, contentColor = sig.text, content = content)
    }
}

/** Title, scrolling fields and the two buttons, which stay in view. Kept apart from [FormDialog] because a text field in a dialog window never goes idle under Robolectric. */
@Composable
fun FormBody(title: String, action: String, enabled: Boolean, onAction: () -> Unit, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, color = ReconTheme.signal.text, style = dialogTitle)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SignalButton("Cancel", onDismiss, Modifier.weight(1f))
            SignalButton(action, onAction, Modifier.weight(1f), filled = true, enabled = enabled)
        }
    }
}

private val DialogShape = RoundedCornerShape(16.dp)
private val dialogTitle get() = ReconType.pageTitle.copy(fontSize = 28.sp, lineHeight = 31.sp)
