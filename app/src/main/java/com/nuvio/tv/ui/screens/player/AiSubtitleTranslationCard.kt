package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.player.aitranslate.SubtitleAiTranslator
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Kalyflix: "Tradução por IA" no painel de legendas. Liga/desliga nesta sessão,
 * escolhe o serviço (Groq ou Gemini) e guarda a chave da pessoa no aparelho.
 */
@Composable
internal fun AiSubtitleTranslationCard(
    onMoveLeft: (() -> Unit)?,
    onFocused: ((String) -> Unit)?
) {
    var showKeyDialog by remember { mutableStateOf(false) }
    val tr = SubtitleAiTranslator
    OverlaySectionCard(title = "Tradução por IA (português)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleChip(
                label = if (tr.enabled) "Ligada" else "Desligada",
                isEnabled = tr.enabled,
                onMoveLeft = onMoveLeft,
                focusKey = "ai_translate_toggle",
                onFocused = onFocused,
                onClick = {
                    if (tr.enabled) tr.setEnabled(false)
                    else if (!tr.setEnabled(true)) showKeyDialog = true
                }
            )
            ToggleChip(
                label = tr.provider.label,
                isEnabled = true,
                focusKey = "ai_translate_provider",
                onFocused = onFocused,
                onClick = { tr.cycleProvider() }
            )
            ToggleChip(
                label = tr.maskedKey().ifBlank { "Chave" },
                isEnabled = tr.hasKey(),
                focusKey = "ai_translate_key",
                onFocused = onFocused,
                onClick = { showKeyDialog = true }
            )
        }
        if (tr.status.isNotBlank()) {
            Text(
                text = tr.status,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f)
            )
        }
    }
    if (showKeyDialog) {
        AiKeyDialog(
            providerLabel = tr.provider.label,
            initial = tr.key(),
            onSave = { v ->
                tr.setKey(tr.provider, v)
                showKeyDialog = false
                if (v.isNotBlank()) tr.setEnabled(true)
            },
            onDismiss = { showKeyDialog = false }
        )
    }
}

@Composable
private fun AiKeyDialog(
    providerLabel: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    NuvioDialog(
        onDismiss = onDismiss,
        title = "Chave do $providerLabel",
        subtitle = if (providerLabel == "Groq") "Crie grátis em console.groq.com/keys" else "Crie grátis em aistudio.google.com/apikey",
        width = 700.dp
    ) {
        Card(
            onClick = { focus.requestFocus() },
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundElevated,
                focusedContainerColor = NuvioTheme.colors.BackgroundElevated
            ),
            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
            scale = CardDefaults.scale(focusedScale = 1f)
        ) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus)
                        .onKeyEvent { e ->
                            e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                                e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                        },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = NuvioTheme.colors.TextPrimary),
                    cursorBrush = SolidColor(NuvioTheme.colors.Primary)
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Cancelar") }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { onSave("") },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Apagar") }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { onSave(value) },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Salvar") }
        }
    }
}
