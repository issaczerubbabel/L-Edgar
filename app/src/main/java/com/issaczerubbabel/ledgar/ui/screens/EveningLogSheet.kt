package com.issaczerubbabel.ledgar.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import com.issaczerubbabel.ledgar.eveninglog.PaymentQuestion
import com.issaczerubbabel.ledgar.ui.components.CommitWhenLeft
import com.issaczerubbabel.ledgar.util.TransactionType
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
    /** Opens Quick log, for cash or a payment no Alert reported. */
    onAddMissing: () -> Unit,
    vm: ReviewInboxViewModel = hiltViewModel()
) {
    val loaded by vm.loadedRows.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val expenseCategories by vm.expenseCategories.collectAsStateWithLifecycle()
    val incomeCategories by vm.incomeCategories.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountOptions = remember(accounts) { accounts.map { Choice(it.id, it.accountName) } }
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
                AllDone(onAddMissing, onClose)
            } else {
                Payment(
                    row = current,
                    left = queue.size,
                    zone = zone,
                    categories = if (current.isIncome) incomeCategories else expenseCategories,
                    accounts = accountOptions,
                    vm = vm,
                    onLater = { later = EveningLog.putOff(later.toList(), current.capture.id).toLongArray() }
                )
            }
        }
    }
}

/** One chip of a [ChoiceChips] row. */
private data class Choice<T>(val key: T, val label: String)

@Composable
private fun ColumnScope.Payment(
    row: CaptureRowUi,
    left: Int,
    zone: ZoneId,
    categories: List<String>,
    accounts: List<Choice<Long>>,
    vm: ReviewInboxViewModel,
    onLater: () -> Unit
) {
    val id = row.capture.id
    var addAnyway by rememberSaveable(id) { mutableStateOf(false) }

    PaymentHeader(row, left, zone)
    when (EveningLog.question(row, addAnyway)) {
        PaymentQuestion.DESCRIBE -> DescribePayment(row, left, categories, accounts, vm, onLater)

        PaymentQuestion.ALREADY_LOGGED -> {
            val match = row.match ?: return
            PaymentBody {
                Text("Already in your Ledger?", style = MaterialTheme.typography.titleSmall)
                Text(
                    EveningLog.matchText(match, accounts.associate { it.key to it.label }),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            PaymentButtons(left, onNotMine = { vm.dismiss(row) }, onLater = onLater, stacked = true) {
                TextButton(onClick = { addAnyway = true }) { Text("Add anyway") }
                Button(onClick = { vm.link(row) }) { Text("Same one") }
            }
        }

        PaymentQuestion.SPLIT_REPAYMENT -> {
            val repayment = row.splitRepayment ?: return
            PaymentBody {
                Text(
                    "${repayment.personName} paying you back for ${repayment.expenseDescription}?",
                    style = MaterialTheme.typography.titleSmall
                )
            }
            PaymentButtons(left, onNotMine = { vm.dismiss(row) }, onLater = onLater, stacked = true) {
                TextButton(onClick = { addAnyway = true }) { Text("Add as income") }
                Button(onClick = { vm.markSplitRepayment(row) }) { Text("Mark paid") }
            }
        }

        PaymentQuestion.SUGGESTED_TRANSFER -> SuggestedTransfer(row, left, accounts, vm, onLater)
    }
}

@Composable
private fun PaymentHeader(row: CaptureRowUi, left: Int, zone: ZoneId) {
    val today = LocalDate.now(zone)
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
            Text(EveningLog.titleOf(row), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                EveningLog.whenText(row, today, zone) + " · " + EveningLog.leftText(left),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            (if (row.isTransferSuggestion) "" else if (row.isDebit) "−" else "+") + formatRupeesExact(row.capture.amount),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

/** The everyday payment: a Description, a Category and Remarks, or a Transfer's other Account. */
@Composable
private fun ColumnScope.DescribePayment(
    row: CaptureRowUi,
    left: Int,
    categories: List<String>,
    accounts: List<Choice<Long>>,
    vm: ReviewInboxViewModel,
    onLater: () -> Unit
) {
    val id = row.capture.id
    // Held here and never copied back from the row, which lags behind fast typing. A new payment
    // starts from its own text: blank, or what was typed before Later or Undo.
    var description by remember(id) { mutableStateOf(row.description) }
    var remarks by remember(id) { mutableStateOf(row.remarks) }
    // Out of the way until wanted, so the buttons stay above the keyboard.
    var showRemarks by remember(id) { mutableStateOf(row.remarks.isNotBlank()) }
    var focusRemarks by remember(id) { mutableStateOf(false) }
    val remarksFocus = remember { FocusRequester() }
    var showNeeds by remember(id) { mutableStateOf(false) }
    // Asked only when it isn't known, and then kept on screen so the pick can be changed.
    val asksAccount = remember(id) { row.capture.accountId == null }
    val typed = row.copy(description = description, remarks = remarks)
    val needs = EveningLog.needs(typed)
    val focusRequester = remember { FocusRequester() }
    // The keyboard stays up from one payment to the next.
    LaunchedEffect(id) { if (!row.isTransfer) focusRequester.requestFocus() }

    val next = {
        if (needs.isEmpty()) {
            vm.confirm(typed)
        } else {
            showNeeds = true
            if (needs.first() == PaymentNeed.DESCRIPTION) focusRequester.requestFocus()
        }
    }

    PaymentBody {
        val missing = showNeeds && PaymentNeed.DESCRIPTION in needs
        OutlinedTextField(
            value = description,
            onValueChange = {
                description = it
                vm.setDescription(id, it)
            },
            label = { Text(if (row.isTransfer) "Description (optional)" else "Description") },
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
        if (asksAccount) {
            AccountChoice(row, accounts, onPick = { vm.setAccount(id, it) }, showNeed = showNeeds && PaymentNeed.ACCOUNT in needs)
        }
        if (row.isTransfer) {
            ChoiceChips(
                label = if (row.isDebit) "Transfer to" else "Transfer from",
                choices = accounts.filter { it.key != row.accountId },
                selected = row.otherAccountId,
                onPick = { vm.setOtherAccount(id, it) },
                need = PaymentNeed.OTHER_ACCOUNT.takeIf { showNeeds && it in needs }
            )
        } else {
            ChoiceChips(
                label = null,
                // The guess leads and stays first, so picking another doesn't move the chips around. A
                // new guess, learned from the payment just confirmed, leads instead.
                choices = remember(id, row.type, row.capture.suggestedCategory, categories) {
                    (listOfNotNull(row.category) + categories.filterNot { it == row.category }).map { Choice(it, it) }
                },
                selected = row.category,
                onPick = { vm.setCategory(id, it) },
                need = PaymentNeed.CATEGORY.takeIf { showNeeds && it in needs }
            )
            if (showRemarks) {
                OutlinedTextField(
                    value = remarks,
                    onValueChange = {
                        remarks = it
                        vm.setRemarks(id, it)
                    },
                    label = { Text("Remarks (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { next() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(remarksFocus)
                )
                LaunchedEffect(Unit) {
                    if (focusRemarks) remarksFocus.requestFocus()
                    focusRemarks = false
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!row.isTransfer && !showRemarks) {
                TextButton(onClick = { showRemarks = true; focusRemarks = true }) { Text("Add remarks") }
            }
            // The bank's direction stays: a Transfer only says where the money went or came from.
            TextButton(
                onClick = {
                    vm.setType(
                        id,
                        when {
                            !row.isTransfer -> TransactionType.TRANSFER
                            row.isDebit -> TransactionType.EXPENSE
                            else -> TransactionType.INCOME
                        }
                    )
                }
            ) { Text(if (row.isTransfer) "Not a Transfer" else "It's a Transfer") }
        }
    }

    PaymentButtons(left, onNotMine = { vm.dismiss(row) }, onLater = onLater) {
        Button(onClick = next) { Text("Next") }
    }
}

/** A waiting debit and credit that look like one Transfer (ADR-0006): one Confirm resolves both. */
@Composable
private fun ColumnScope.SuggestedTransfer(
    row: CaptureRowUi,
    left: Int,
    accounts: List<Choice<Long>>,
    vm: ReviewInboxViewModel,
    onLater: () -> Unit
) {
    val credit = row.transferPartner ?: return
    var showNeeds by remember(row.capture.id) { mutableStateOf(false) }
    val needs = EveningLog.needs(row)
    PaymentBody {
        AccountChoice(row, accounts, "From", onPick = { vm.setAccount(row.capture.id, it) }, showNeed = showNeeds && PaymentNeed.ACCOUNT in needs)
        AccountChoice(
            credit, accounts, "To",
            onPick = { vm.setAccount(credit.capture.id, it) },
            showNeed = showNeeds && PaymentNeed.OTHER_ACCOUNT in needs,
            need = PaymentNeed.OTHER_ACCOUNT
        )
    }
    // Not mine would only answer for one of the two, so they are split first.
    PaymentButtons(left, onNotMine = null, onLater = onLater, stacked = true) {
        TextButton(onClick = { vm.split(row) }) { Text("Two payments") }
        Button(onClick = { if (needs.isEmpty()) vm.confirm(row) else showNeeds = true }) { Text("Transfer") }
    }
}

/** The Account of [row], a guess shown as "HDFC Savings?" and not picked until it is tapped. */
@Composable
private fun AccountChoice(
    row: CaptureRowUi,
    accounts: List<Choice<Long>>,
    name: String = "Account",
    onPick: (Long) -> Unit,
    showNeed: Boolean,
    need: PaymentNeed = PaymentNeed.ACCOUNT
) {
    val first = remember(row.capture.id) { row.accountId }
    ChoiceChips(
        label = row.capture.accountHint?.let { "$name (XX$it)" } ?: name,
        choices = accounts.sortedByDescending { it.key == first }
            .map { if (row.accountIsGuess && it.key == row.accountId) it.copy(label = it.label + "?") else it },
        selected = row.accountId.takeUnless { row.accountIsGuess },
        onPick = onPick,
        need = need.takeIf { showNeed }
    )
}

/** A row of chips to pick one from, with what's missing under it once Next has asked for it. */
@Composable
private fun <T> ChoiceChips(label: String?, choices: List<Choice<T>>, selected: T?, onPick: (T) -> Unit, need: PaymentNeed?) {
    Column {
        label?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            choices.forEach { choice ->
                FilterChip(selected = choice.key == selected, onClick = { onPick(choice.key) }, label = { Text(choice.label) })
            }
        }
        need?.let {
            Text(
                it.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

/** What a payment asks for. It scrolls when the keyboard leaves little room; the buttons under it don't. */
@Composable
private fun ColumnScope.PaymentBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        content = content
    )
}

/**
 * Not mine and Later on the left, the answers on the right. [stacked] puts two answers on a line of
 * their own, with the main one always at the bottom right.
 */
@Composable
private fun PaymentButtons(
    left: Int,
    onNotMine: (() -> Unit)?,
    onLater: () -> Unit,
    stacked: Boolean = false,
    answers: @Composable () -> Unit
) {
    val aside: @Composable () -> Unit = {
        onNotMine?.let { TextButton(onClick = it) { Text("Not mine") } }
        // With one payment left there is nothing to put it behind.
        if (left > 1) TextButton(onClick = onLater) { Text("Later") }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (stacked) Row { aside() }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!stacked) aside()
            Spacer(Modifier.weight(1f))
            answers()
        }
    }
}

@Composable
private fun AllDone(onAddMissing: () -> Unit, onClose: () -> Unit) {
    Text(
        "That's everything for now.",
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
    Text(
        "Paid in cash, or is a payment missing?",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = onAddMissing) { Text("Add a missing one") }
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
