package com.issaczerubbabel.ledgar.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.issaczerubbabel.ledgar.data.repository.UndoableAction
import com.issaczerubbabel.ledgar.eveninglog.EveningLog
import com.issaczerubbabel.ledgar.eveninglog.PaymentNeed
import com.issaczerubbabel.ledgar.ui.components.CommitWhenLeft
import com.issaczerubbabel.ledgar.util.formatRupeesExact
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowUi
import com.issaczerubbabel.ledgar.viewmodel.ReviewInboxViewModel
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Evening log: the waiting payments one at a time, each needing the user's own Description
 * (ADR-0014). Everything it saves goes through To review's view model, so Confirm, Undo and what
 * the app learns are the same in both places. The rules are in [EveningLog].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EveningLogSheet(
    onClose: () -> Unit,
    /** Opens the app on To review, for what this sheet leaves out: the amount, the date, a Split. */
    onOpenToReview: () -> Unit,
    vm: ReviewInboxViewModel = hiltViewModel()
) {
    val loaded by vm.loadedRows.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val expenseCategories by vm.expenseCategories.collectAsStateWithLifecycle()
    val incomeCategories by vm.incomeCategories.collectAsStateWithLifecycle()
    // Payments put off with Later, in the order they were.
    var later by rememberSaveable { mutableStateOf(longArrayOf()) }
    val zone = remember { ZoneId.systemDefault() }

    CommitWhenLeft(vm::commitPending)

    // Read before the sheet slides in, so it never opens empty and then jumps.
    val rows = loaded ?: return
    val queue = remember(rows, later) { EveningLog.queue(rows, later.toList(), zone) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Evening log",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(onClick = onOpenToReview) { Text("Open To review") }
            }

            // Above the payment: the sheet grows upwards, so the buttons stay put when this comes and goes.
            pending?.let { UndoRow(it, onUndo = { vm.undo(it) }) }

            val current = queue.firstOrNull()
            if (current == null) {
                AllDone(onClose)
            } else {
                Payment(
                    row = current,
                    left = queue.size,
                    zone = zone,
                    categories = if (current.isIncome) incomeCategories else expenseCategories,
                    onDescriptionChange = { vm.setDescription(current.capture.id, it) },
                    onRemarksChange = { vm.setRemarks(current.capture.id, it) },
                    onPickCategory = { vm.setCategory(current.capture.id, it) },
                    onNext = vm::confirm,
                    onLater = { later = EveningLog.putOff(later.toList(), current.capture.id).toLongArray() },
                    onNotMine = { vm.dismiss(current) }
                )
            }
        }
    }
}

@Composable
private fun Payment(
    row: CaptureRowUi,
    left: Int,
    zone: ZoneId,
    categories: List<String>,
    onDescriptionChange: (String) -> Unit,
    onRemarksChange: (String) -> Unit,
    onPickCategory: (String) -> Unit,
    onNext: (CaptureRowUi) -> Unit,
    onLater: () -> Unit,
    onNotMine: () -> Unit
) {
    val id = row.capture.id
    val today = LocalDate.now(zone)
    // Held here and never copied back from the row, which lags behind fast typing. A new payment
    // starts from its own text: blank, or what was typed before Later or Undo.
    var description by remember(id) { mutableStateOf(row.description) }
    var remarks by remember(id) { mutableStateOf(row.remarks) }
    var showNeeds by remember(id) { mutableStateOf(false) }
    val typed = row.copy(description = description, remarks = remarks)
    val needs = EveningLog.needs(typed)
    val blocked = EveningLog.blockedReason(row)
    val focusRequester = remember { FocusRequester() }
    // The keyboard stays up from one payment to the next.
    LaunchedEffect(id, blocked == null) { if (blocked == null) focusRequester.requestFocus() }

    val next = {
        if (needs.isEmpty()) {
            onNext(typed)
        } else {
            showNeeds = true
            if (needs.first() == PaymentNeed.DESCRIPTION) focusRequester.requestFocus()
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = EveningLog.spoken(row, left, today, zone)
                liveRegion = LiveRegionMode.Polite
            }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(row.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                EveningLog.whenText(row, today, zone) + " · " + EveningLog.leftText(left),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            (if (row.isDebit) "−" else "+") + formatRupeesExact(row.capture.amount),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(start = 12.dp)
        )
    }

    if (blocked != null) {
        Text(blocked, style = MaterialTheme.typography.bodyMedium)
    } else {
        val missing = showNeeds && PaymentNeed.DESCRIPTION in needs
        OutlinedTextField(
            value = description,
            onValueChange = {
                description = it
                onDescriptionChange(it)
            },
            label = { Text("Description") },
            supportingText = if (missing) {
                { Text(PaymentNeed.DESCRIPTION.message) }
            } else null,
            isError = missing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { next() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
        )
        CategoryChips(
            // The guess leads and stays first, so picking another doesn't move the chips around.
            categories = remember(id, categories) { listOfNotNull(row.category) + categories.filterNot { it == row.category } },
            selected = row.category,
            onPick = onPickCategory
        )
        if (showNeeds && PaymentNeed.CATEGORY in needs) {
            Text(
                PaymentNeed.CATEGORY.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        OutlinedTextField(
            value = remarks,
            onValueChange = {
                remarks = it
                onRemarksChange(it)
            },
            label = { Text("Remarks (optional)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { next() }),
            modifier = Modifier.fillMaxWidth()
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onNotMine) { Text("Not mine") }
        // With one payment left there is nothing to put it behind.
        if (left > 1) TextButton(onClick = onLater) { Text("Later") }
        Spacer(Modifier.weight(1f))
        if (blocked == null) Button(onClick = next) { Text("Next") }
    }
}

@Composable
private fun CategoryChips(categories: List<String>, selected: String?, onPick: (String) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        categories.forEach { category ->
            FilterChip(selected = category == selected, onClick = { onPick(category) }, label = { Text(category) })
        }
    }
}

@Composable
private fun AllDone(onClose: () -> Unit) {
    Text(
        "That's everything for now.",
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
    Row(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.weight(1f))
        Button(onClick = onClose) { Text("Done") }
    }
}

/** The last decision and its Undo, in the sheet itself: a snackbar would cover part of it. */
@Composable
private fun UndoRow(action: UndoableAction, onUndo: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            Text(
                action.message,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
            TextButton(onClick = onUndo) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}
