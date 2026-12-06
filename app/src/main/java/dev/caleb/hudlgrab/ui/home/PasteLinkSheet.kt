package dev.caleb.hudlgrab.ui.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.ui.theme.Brand
import dev.caleb.hudlgrab.web.PasteAction
import dev.caleb.hudlgrab.web.PasteRules

private fun clipboardText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java)
        ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasteLinkSheet(onDismiss: () -> Unit, onAction: (PasteAction) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(PasteRules.clipboardUrl(clipboardText(context)).orEmpty()) }
    var error by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Brand.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Paste link", color = Brand.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Video link") },
                singleLine = true,
                isError = error,
                trailingIcon = {
                    if (text.isNotEmpty()) IconButton(onClick = { text = ""; error = false }) {
                        Icon(Icons.Filled.Close, "Clear")
                    }
                },
                supportingText = { Text(if (error) "Enter a full link" else "Paste a Hudl video page or stream link.") },
            )
            OutlinedButton(onClick = {
                clipboardText(context)?.trim()?.let { text = it; error = false }
            }) { Text("From clipboard", color = Brand.text) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = Brand.muted) }
                Button(
                    onClick = {
                        val action = PasteRules.parse(text)
                        if (action == PasteAction.Invalid) error = true else onAction(action)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Brand.accent),
                ) { Text("Go") }
            }
        }
    }
}
