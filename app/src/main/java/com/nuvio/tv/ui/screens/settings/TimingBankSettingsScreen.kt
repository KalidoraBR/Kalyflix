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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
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
import com.nuvio.tv.data.timingbank.BankImportState
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
fun TimingBankSettingsContent(
    viewModel: TimingBankSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null
) {
    val url by viewModel.url.collectAsStateWithLifecycle()
    val bank by viewModel.bank.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsDetailHeader(
            title = stringResource(R.string.timing_bank_settings_title),
            subtitle = stringResource(R.string.timing_bank_settings_subtitle)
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
                    item(key = "timing_bank_link") {
                        SettingsActionRow(
                            title = stringResource(R.string.timing_bank_link_title),
                            subtitle = stringResource(R.string.timing_bank_link_subtitle),
                            // O link da acesso a planilha: a tela so diz se existe.
                            value = stringResource(
                                if (url.isNotEmpty()) R.string.timing_bank_link_set else R.string.timing_bank_link_not_set
                            ),
                            onClick = { showDialog = true },
                            modifier = initialFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
                        )
                    }
                    item(key = "timing_bank_refresh") {
                        SettingsActionRow(
                            title = stringResource(R.string.timing_bank_refresh_title),
                            subtitle = stringResource(R.string.timing_bank_refresh_subtitle),
                            value = refreshStatus(bank),
                            onClick = viewModel::refresh
                        )
                    }
                }
                SettingsVerticalScrollIndicators(state = listState)
            }
        }
    }

    if (showDialog) {
        TimingBankLinkDialog(
            hasLink = url.isNotEmpty(),
            onSave = { value -> viewModel.saveUrl(value).also { if (it) showDialog = false } },
            onClear = {
                viewModel.saveUrl("")
                showDialog = false
            },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun refreshStatus(bank: TimingBankUiState): String {
    if (!bank.hasLink) return stringResource(R.string.timing_bank_refresh_missing)
    val status = when (bank.importState) {
        BankImportState.IDLE -> ""
        BankImportState.LOADING -> stringResource(R.string.timing_bank_refresh_loading)
        BankImportState.FAILED -> stringResource(R.string.timing_bank_refresh_failed)
        BankImportState.READY ->
            stringResource(R.string.timing_bank_refresh_ready, bank.fixedSeriesCount, bank.bankEpisodeCount)
    }
    if (bank.queuedCount == 0) return status
    return stringResource(R.string.timing_bank_refresh_queue, status, bank.queuedCount).removePrefix(" \u00B7 ")
}

@Composable
private fun TimingBankLinkDialog(
    hasLink: Boolean,
    onSave: (String) -> Boolean,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val inputFocusRequester = remember { FocusRequester() }
    val saveFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(NuvioTheme.radii.md)

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.timing_bank_link_title),
        subtitle = stringResource(
            if (invalid) R.string.timing_bank_link_invalid else R.string.timing_bank_link_subtitle
        ),
        width = 700.dp
    ) {
        Card(
            onClick = { inputFocusRequester.requestFocus() },
            modifier = Modifier.fillMaxWidth(),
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
                    onValueChange = {
                        value = it
                        invalid = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inputFocusRequester)
                        // O campo de texto prende a seta para baixo; sem isto nao se chega ao Salvar.
                        .onPreviewKeyEvent { event ->
                            val down = event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                            if (down && event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                saveFocusRequester.requestFocus()
                            }
                            down
                        }
                        .onKeyEvent { event ->
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                                event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                        },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        keyboardController?.hide()
                        saveFocusRequester.requestFocus()
                    }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = NuvioTheme.colors.TextPrimary,
                        textDirection = TextDirection.Ltr
                    ),
                    cursorBrush = SolidColor(NuvioTheme.colors.TextPrimary),
                    decorationBox = { innerTextField ->
                        if (value.isEmpty()) {
                            Text(
                                text = "https://",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NuvioTheme.colors.TextTertiary
                            )
                        }
                        innerTextField()
                    }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, androidx.compose.ui.Alignment.End)
        ) {
            LinkDialogButton(stringResource(R.string.action_cancel), onClick = onDismiss)
            if (hasLink) LinkDialogButton(stringResource(R.string.action_clear), onClick = onClear)
            LinkDialogButton(stringResource(R.string.action_save), Modifier.focusRequester(saveFocusRequester)) {
                if (value.isBlank()) onDismiss() else invalid = !onSave(value)
            }
        }
    }
}

@Composable
private fun LinkDialogButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
