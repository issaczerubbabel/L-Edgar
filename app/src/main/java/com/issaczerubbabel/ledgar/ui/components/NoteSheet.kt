package com.issaczerubbabel.ledgar.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.issaczerubbabel.ledgar.util.DescriptionSuggestion

/**
 * The Description chip's text: what was typed, cut short so the row stays easy to scan. Without a
 * Description it says when there are Remarks, which open from the same chip.
 */
fun descriptionChipLabel(description: String, remarks: String = ""): String {
    val text = description.trim()
    return when {
        text.isEmpty() -> if (remarks.isBlank()) "Description" else "Remarks added"
        text.length > MAX_CHIP_CHARS -> text.take(MAX_CHIP_CHARS).trimEnd() + "…"
        else -> text
    }
}

private const val MAX_CHIP_CHARS = 24

/**
 * The Description and Remarks of a Transaction being added. Shared by Add Transaction and Quick
 * Add, which has no Remarks ([remarks] null).
 *
 * [onSave] is set when Save was tapped without the Description it needs (`DescriptionRule`): the
 * sheet says so, and its button saves instead of only closing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteSheet(
    description: String,
    onDescriptionChange: (String) -> Unit,
    onDismiss: () -> Unit,
    remarks: String? = null,
    onRemarksChange: (String) -> Unit = {},
    suggestions: List<DescriptionSuggestion> = emptyList(),
    accountNames: Map<Long, String> = emptyMap(),
    onPickSuggestion: (DescriptionSuggestion) -> String? = { null },
    onSave: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // What the last picked suggestion filled, read out by TalkBack and shown under the chips.
    var filledNote by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    // Held here so a picked suggestion puts the cursor after the text, not where the typing stopped.
    // Never copied back from [description]: while typing fast that lags behind, and letters get lost.
    var descriptionField by remember { mutableStateOf(TextFieldValue(description, TextRange(description.length))) }
    val missing = onSave != null && descriptionField.text.isBlank()
    val finish: () -> Unit = {
        if (!missing) {
            onDismiss()
            onSave?.invoke()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (remarks == null) "Description" else "Note", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = descriptionField,
                onValueChange = {
                    descriptionField = it
                    onDescriptionChange(it.text)
                },
                label = { Text("Description") },
                supportingText = if (missing) {
                    { Text("Needed to save. What was this?") }
                } else null,
                isError = missing,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (remarks == null) ImeAction.Done else ImeAction.Next
                ),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
            if (suggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it.description.lowercase() }) { suggestion ->
                        val label = listOfNotNull(suggestion.description, suggestion.category).joinToString(" · ")
                        val spoken = listOfNotNull(suggestion.description, suggestion.category, suggestion.accountId?.let { accountNames[it] })
                            .joinToString(", ", prefix = "Use ")
                        SuggestionChip(
                            onClick = {
                                filledNote = onPickSuggestion(suggestion)
                                descriptionField = TextFieldValue(suggestion.description, TextRange(suggestion.description.length))
                            },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) { contentDescription = spoken }
                        )
                    }
                }
            }
            filledNote?.let { note ->
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            remarks?.let {
                OutlinedTextField(
                    value = it,
                    onValueChange = onRemarksChange,
                    label = { Text("Remarks (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(onClick = finish, enabled = !missing, modifier = Modifier.fillMaxWidth()) {
                Text(if (onSave != null) "Save" else "Done")
            }
        }
    }
}
