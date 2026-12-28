package dev.mozu.android.ui.voices

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mozu.android.AppContainer
import dev.mozu.android.R
import dev.mozu.android.tts.VoiceStore
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.BadgeIcon
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.ListGroupScope
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.RefreshOnResume
import dev.mozu.android.ui.components.StopOnLeave
import dev.mozu.android.ui.components.UiText
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.components.asString
import dev.mozu.android.ui.components.contentRow
import dev.mozu.android.ui.components.listGroupColors
import dev.mozu.android.ui.components.rememberSavedTextFieldState
import dev.mozu.android.ui.components.sliderRow
import dev.mozu.android.ui.speech.Speaker
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import kotlin.math.roundToInt

/** 話し方の選択肢。instructions は読み上げモデルへの指示なので、表示言語によらず日本語にする。 */
private enum class StylePreset(@param:StringRes val label: Int, val instructions: String) {
    STANDARD(R.string.style_standard, ""),
    CLEAR(R.string.style_clear, "少し早口で、はきはきと明瞭に話す"),
    CALM(R.string.style_calm, "落ち着いた優しいトーンでゆっくり話す"),
    CHEERFUL(R.string.style_cheerful, "明るく元気よく、聞き取りやすく話す"),
}

private class VoiceActions(
    val onSelect: (String) -> Unit,
    val onPreview: (String) -> Unit,
    val onRename: (String) -> Unit,
    val onDelete: (String) -> Unit,
)

/** 読み上げに使う声と話し方。 */
@Composable
fun VoicesScreen(container: AppContainer, onAddVoice: () -> Unit, onOpenModels: () -> Unit) {
    val viewModel = viewModel {
        VoicesViewModel(container.settings, container.voices, container.tts, container.engines)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val previewText = stringResource(R.string.voices_preview_text)

    RefreshOnResume(viewModel::refresh)
    StopOnLeave(viewModel::stopPreview)

    VoicesScreen(
        uiState = uiState,
        actions = VoiceActions(
            onSelect = viewModel::select,
            onPreview = { viewModel.togglePreview(it, previewText) },
            onRename = viewModel::askRename,
            onDelete = viewModel::askDelete,
        ),
        onAddVoice = onAddVoice,
        onOpenModels = onOpenModels,
        onCaptionChange = viewModel::setCaption,
        onInstructionsChange = viewModel::setInstructions,
        onSpeedChange = viewModel::setSpeed,
    )

    when (val dialog = uiState.dialog) {
        is VoiceDialog.Rename -> RenameDialog(
            dialog = dialog,
            onDismiss = viewModel::dismissDialog,
            onConfirm = { viewModel.rename(dialog.voice, it) },
        )
        is VoiceDialog.Delete -> DeleteDialog(
            dialog = dialog,
            onDismiss = viewModel::dismissDialog,
            onConfirm = { viewModel.delete(dialog.voice) },
        )
        null -> Unit
    }
}

@Composable
private fun VoicesScreen(
    uiState: VoicesUiState,
    actions: VoiceActions,
    onAddVoice: () -> Unit,
    onOpenModels: () -> Unit,
    onCaptionChange: (String) -> Unit,
    onInstructionsChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
) {
    AppScreen(title = stringResource(R.string.tab_voices)) {
        val voices = uiState.voices ?: return@AppScreen
        if (!uiState.modelReady) {
            val title = stringResource(R.string.voices_needs_model)
            val detail = stringResource(R.string.voices_needs_model_detail)
            ListGroup {
                actionRow(
                    title = title,
                    supporting = detail,
                    leading = { BadgeIcon(R.drawable.ic_download) },
                    onClick = onOpenModels,
                )
            }
        }

        val addTitle = stringResource(R.string.voices_add)
        val addDetail = stringResource(R.string.voices_add_detail)
        ListGroup(
            title = stringResource(R.string.voices_section),
            footer = uiState.preview.error?.asString() ?: stringResource(R.string.voices_footer),
        ) {
            (voices + VoiceStore.NONE).forEach { voice ->
                voiceRow(
                    voice = voice,
                    selected = voice == uiState.active,
                    previewPhase = uiState.preview.phase
                        .takeIf { uiState.previewing == voice } ?: Speaker.Phase.IDLE,
                    previewEnabled = uiState.modelReady,
                    actions = actions,
                )
            }
            actionRow(
                title = addTitle,
                supporting = addDetail,
                leading = { MozuIcon(R.drawable.ic_add) },
                onClick = onAddVoice,
            )
        }

        StyleGroup(
            style = uiState.style,
            usesCaption = uiState.active == VoiceStore.NONE,
            onCaptionChange = onCaptionChange,
            onInstructionsChange = onInstructionsChange,
            onSpeedChange = onSpeedChange,
        )
    }
}

private fun ListGroupScope.voiceRow(
    voice: String,
    selected: Boolean,
    previewPhase: Speaker.Phase,
    previewEnabled: Boolean,
    actions: VoiceActions,
) = row { shapes ->
    SegmentedListItem(
        selected = selected,
        onClick = { actions.onSelect(voice) },
        shapes = shapes,
        colors = listGroupColors(),
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = if (voice == VoiceStore.NONE) {
            { Text(stringResource(R.string.voices_none_detail)) }
        } else {
            null
        },
        trailingContent = {
            Row {
                IconButton(onClick = { actions.onPreview(voice) }, enabled = previewEnabled) {
                    PreviewIcon(previewPhase)
                }
                if (voice != VoiceStore.NONE) {
                    VoiceMenu(
                        onRename = { actions.onRename(voice) },
                        onDelete = { actions.onDelete(voice) },
                    )
                }
            }
        },
    ) { Text(voiceLabel(voice)) }
}

@Composable
private fun PreviewIcon(phase: Speaker.Phase) = when (phase) {
    Speaker.Phase.IDLE ->
        MozuIcon(R.drawable.ic_play_arrow, stringResource(R.string.voices_preview))
    Speaker.Phase.PREPARING ->
        CircularWavyProgressIndicator(Modifier.size(IconButtonDefaults.smallIconSize))
    Speaker.Phase.PLAYING ->
        MozuIcon(R.drawable.ic_stop, stringResource(R.string.voices_preview_stop))
}

@Composable
private fun voiceLabel(voice: String): String = if (voice == VoiceStore.NONE) {
    stringResource(R.string.voices_none)
} else {
    VoiceStore.baseName(voice).replaceFirstChar { it.titlecase() }
}

@Composable
private fun VoiceMenu(onRename: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        MozuIcon(R.drawable.ic_more_vert, stringResource(R.string.action_more))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.voices_rename)) },
            leadingIcon = { MozuIcon(R.drawable.ic_edit) },
            onClick = {
                expanded = false
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_delete)) },
            leadingIcon = { MozuIcon(R.drawable.ic_delete) },
            onClick = {
                expanded = false
                onDelete()
            },
        )
    }
}

@Composable
private fun StyleGroup(
    style: SpeakingStyle,
    usesCaption: Boolean,
    onCaptionChange: (String) -> Unit,
    onInstructionsChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
) {
    val speedTitle = stringResource(R.string.style_speed)
    val speedValue = stringResource(R.string.style_speed_value, style.speed)
    ListGroup(
        title = stringResource(R.string.style_section),
        footer = stringResource(R.string.style_footer),
    ) {
        if (usesCaption) {
            contentRow {
                OutlinedTextField(
                    state = rememberSavedTextFieldState(style.caption, onCaptionChange),
                    label = { Text(stringResource(R.string.style_caption)) },
                    placeholder = { Text(stringResource(R.string.style_caption_example)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        contentRow { StylePicker(style.instructions, onInstructionsChange) }
        sliderRow(
            title = speedTitle,
            value = style.speed,
            valueLabel = speedValue,
            range = 0.7f..1.5f,
            onValueChange = { onSpeedChange((it * 20).roundToInt() / 20f) },
        )
    }
}

@Composable
private fun StylePicker(instructions: String, onInstructionsChange: (String) -> Unit) {
    var custom by rememberSaveable {
        mutableStateOf(StylePreset.entries.none { it.instructions == instructions })
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(stringResource(R.string.style_mood))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            StylePreset.entries.forEach {
                StyleChip(it.label, selected = !custom && instructions == it.instructions) {
                    custom = false
                    onInstructionsChange(it.instructions)
                }
            }
            StyleChip(R.string.style_custom, selected = custom) { custom = true }
        }
        if (custom) {
            OutlinedTextField(
                state = rememberSavedTextFieldState(instructions, onInstructionsChange),
                label = { Text(stringResource(R.string.style_instructions)) },
                placeholder = { Text(stringResource(R.string.style_instructions_example)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StyleChip(@StringRes label: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringResource(label)) },
        leadingIcon = if (selected) {
            {
                MozuIcon(R.drawable.ic_check, modifier = Modifier.size(FilterChipDefaults.IconSize))
            }
        } else {
            null
        },
    )
}

@Composable
private fun RenameDialog(
    dialog: VoiceDialog.Rename,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val name = rememberTextFieldState(VoiceStore.baseName(dialog.voice))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voices_rename)) },
        text = { VoiceNameField(name, error = dialog.error) },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.text.toString()) },
                shapes = ButtonDefaults.shapes(),
                enabled = name.text.isNotEmpty(),
            ) { Text(stringResource(R.string.action_change)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun DeleteDialog(
    dialog: VoiceDialog.Delete,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { MozuIcon(R.drawable.ic_delete) },
        title = { Text(stringResource(R.string.delete_title, voiceLabel(dialog.voice))) },
        text = {
            Text(dialog.error?.asString() ?: stringResource(R.string.voices_delete_detail))
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** 声の名前。ファイル名と読み上げ API の識別子を兼ねるため、使える文字だけを受け付ける。 */
@Composable
internal fun VoiceNameField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    error: UiText? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(R.string.voice_name)) },
        supportingText = {
            Text(error?.asString() ?: stringResource(R.string.voice_name_rule))
        },
        isError = error != null,
        inputTransformation = InputTransformation.byValue { _, proposed ->
            proposed.filter(VoiceStore::isNameChar)
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        lineLimits = TextFieldLineLimits.SingleLine,
    )
}

@PreviewLightDark
@Composable
private fun VoicesScreenPreview() {
    MozuTheme {
        VoicesScreen(
            uiState = VoicesUiState(
                voices = listOf(VoiceStore.fileName("alice")),
                active = VoiceStore.fileName("alice"),
                style = SpeakingStyle(caption = "", instructions = "", speed = 1f),
            ),
            actions = VoiceActions({}, {}, {}, {}),
            onAddVoice = {},
            onOpenModels = {},
            onCaptionChange = {},
            onInstructionsChange = {},
            onSpeedChange = {},
        )
    }
}
