@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.LivePlaylist
import com.nuvio.tv.domain.model.LivePlaylistKind
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay
import com.nuvio.tv.ui.theme.NuvioTheme

/** KALYFLIX: Ajustes > Integracoes > Lista de IPTV. */
@Composable
fun LivePlaylistSettingsContent(
    viewModel: LivePlaylistSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<LivePlaylistKind?>(null) }
    var opened by remember { mutableStateOf<LivePlaylist?>(null) }
    val phoneFocus = remember { FocusRequester() }

    Box(Modifier.fillMaxSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsDetailHeader(
                title = stringResource(R.string.live_list_title),
                subtitle = stringResource(R.string.live_list_subtitle)
            )
            SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val listState = rememberLazyListState()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "add_m3u") {
                            SettingsActionRow(
                                title = stringResource(R.string.live_list_add_m3u),
                                subtitle = stringResource(R.string.live_list_add_m3u_subtitle),
                                leadingIcon = Icons.Default.Add,
                                onClick = { adding = LivePlaylistKind.M3U },
                                modifier = initialFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
                            )
                        }
                        item(key = "add_xtream") {
                            SettingsActionRow(
                                title = stringResource(R.string.live_list_add_xtream),
                                subtitle = stringResource(R.string.live_list_add_xtream_subtitle),
                                leadingIcon = Icons.Default.Add,
                                onClick = { adding = LivePlaylistKind.XTREAM }
                            )
                        }
                        item(key = "add_phone") {
                            SettingsActionRow(
                                title = stringResource(R.string.live_list_add_phone),
                                subtitle = stringResource(state.qrError ?: R.string.live_list_add_phone_subtitle),
                                leadingIcon = Icons.Default.QrCode2,
                                onClick = viewModel::startPhone,
                                modifier = Modifier.focusRequester(phoneFocus)
                            )
                        }
                        items(state.rows, key = { it.playlist.id }) { row ->
                            SettingsActionRow(
                                title = row.playlist.name,
                                subtitle = stringResource(
                                    if (row.playlist.kind == LivePlaylistKind.M3U) R.string.live_list_kind_m3u else R.string.live_list_kind_xtream
                                ),
                                value = when {
                                    row.error != null -> stringResource(row.error.message())
                                    row.channels != null -> pluralStringResource(R.plurals.live_tv_channels, row.channels, row.channels)
                                    else -> stringResource(R.string.live_list_checking)
                                },
                                leadingIcon = Icons.Default.LiveTv,
                                onClick = { opened = row.playlist }
                            )
                        }
                    }
                    SettingsVerticalScrollIndicators(state = listState)
                }
            }
        }
        if (state.qrUrl != null) {
            QrCodeOverlay(
                qrBitmap = state.qrBitmap,
                serverUrl = state.qrUrl,
                instruction = stringResource(R.string.live_list_phone_instruction),
                onClose = {
                    phoneFocus.requestFocus()
                    viewModel.stopPhone()
                }
            )
        }
    }

    adding?.let { kind ->
        fun close() {
            viewModel.clearForm()
            adding = null
        }
        PlaylistFormDialog(
            kind = kind,
            state = state,
            onEdited = viewModel::clearForm,
            onSave = { name, url, user, password -> viewModel.save(kind, name, url, user, password) { adding = null } },
            onDismiss = ::close
        )
    }
    opened?.let { playlist ->
        PlaylistOptionsDialog(
            playlist = playlist,
            onRefresh = {
                viewModel.refresh(playlist)
                opened = null
            },
            onRemove = {
                viewModel.remove(playlist)
                opened = null
                initialFocusRequester?.let { runCatching { it.requestFocus() } }
            },
            onDismiss = { opened = null }
        )
    }
}

@Composable
private fun PlaylistOptionsDialog(playlist: LivePlaylist, onRefresh: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    NuvioDialog(
        onDismiss = onDismiss,
        title = playlist.name,
        subtitle = if (confirming) stringResource(R.string.live_list_remove_confirm) else null,
        width = 560.dp
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            FormButton(stringResource(R.string.action_cancel), onClick = onDismiss)
            if (!confirming) FormButton(stringResource(R.string.live_list_refresh), onClick = onRefresh)
            FormButton(stringResource(R.string.live_list_remove)) { if (confirming) onRemove() else confirming = true }
        }
    }
}

@Composable
private fun PlaylistFormDialog(
    kind: LivePlaylistKind,
    state: LivePlaylistUiState,
    onEdited: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val account = kind == LivePlaylistKind.XTREAM
    // Endereco, usuario, senha e nome; o link M3U so usa o primeiro e o ultimo.
    val labels = if (account) {
        listOf(R.string.live_list_field_server, R.string.live_list_field_user, R.string.live_list_field_password, R.string.live_list_field_name)
    } else {
        listOf(R.string.live_list_field_link, R.string.live_list_field_name)
    }
    val values = remember { mutableStateListOf(*Array(labels.size) { "" }) }
    val cards = remember { List(labels.size + 1) { FocusRequester() } }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(if (account) R.string.live_list_add_xtream else R.string.live_list_add_m3u),
        subtitle = stringResource(
            when {
                state.checking -> R.string.live_list_checking
                state.formError != null -> state.formError
                account -> R.string.live_list_add_xtream_subtitle
                else -> R.string.live_list_add_m3u_subtitle
            }
        ),
        width = 700.dp,
        contentSpacing = 10.dp
    ) {
        labels.forEachIndexed { index, label ->
            FormField(
                label = stringResource(label),
                value = values[index],
                onValue = {
                    values[index] = it
                    if (state.formError != null) onEdited()
                },
                secret = label == R.string.live_list_field_password,
                address = index == 0,
                card = cards[index],
                next = cards[index + 1]
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.End)
        ) {
            FormButton(stringResource(R.string.action_cancel), onClick = onDismiss)
            FormButton(
                stringResource(if (state.canForce) R.string.live_list_save_anyway else R.string.action_save),
                Modifier.focusRequester(cards.last())
            ) {
                if (account) onSave(values[3], values[0], values[1], values[2]) else onSave(values[1], values[0], "", "")
            }
        }
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    secret: Boolean,
    address: Boolean,
    card: FocusRequester,
    next: FocusRequester
) {
    val input = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    Card(
        onClick = { input.requestFocus() },
        modifier = Modifier.fillMaxWidth().focusRequester(card),
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundElevated,
            focusedContainerColor = NuvioTheme.colors.BackgroundElevated
        ),
        border = CardDefaults.border(
            border = Border(BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border), shape = shape),
            focusedBorder = Border(NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), shape = shape)
        ),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f)
    ) {
        Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.md)) {
            BasicTextField(
                value = value,
                onValueChange = onValue,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(input)
                    .onFocusChanged { typing = it.isFocused }
                    // O campo de texto prende as setas; sem isto nao se sai dele.
                    .onPreviewKeyEvent { event ->
                        val target = when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_DOWN -> next
                            KeyEvent.KEYCODE_DPAD_UP -> card
                            else -> return@onPreviewKeyEvent false
                        }
                        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) target.requestFocus()
                        true
                    }
                    .onKeyEvent { event ->
                        event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                            event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                    },
                singleLine = true,
                visualTransformation = if (secret && !typing) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = when {
                        secret -> KeyboardType.Password
                        address -> KeyboardType.Uri
                        else -> KeyboardType.Text
                    },
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    next.requestFocus()
                }),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = NuvioTheme.colors.TextPrimary),
                cursorBrush = SolidColor(NuvioTheme.colors.TextPrimary),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextTertiary)
                    }
                    inner()
                }
            )
        }
    }
}

@Composable
private fun FormButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioTheme.colors.Secondary,
            focusedContentColor = NuvioTheme.colors.OnSecondary
        ),
        shape = ButtonDefaults.shape(NuvioTheme.shapes.button)
    ) { Text(text) }
}
