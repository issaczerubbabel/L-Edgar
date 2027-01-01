package com.issaczerubbabel.ledgar.viewmodel

import com.issaczerubbabel.ledgar.capture.CaptureTrace
import com.issaczerubbabel.ledgar.capture.categorize.ConfidenceBand
import com.issaczerubbabel.ledgar.capture.displayTitle
import com.issaczerubbabel.ledgar.capture.pair.SplitRepaymentMatch
import com.issaczerubbabel.ledgar.capture.source.AlertSource
import com.issaczerubbabel.ledgar.data.local.entity.CaptureAlert
import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.data.local.entity.ExpenseRecord
import com.issaczerubbabel.ledgar.data.repository.CaptureEdits
import com.issaczerubbabel.ledgar.split.SplitDraft
import com.issaczerubbabel.ledgar.util.DescriptionRule
import com.issaczerubbabel.ledgar.util.TransactionType

/** One Alert as the card's Original text shows it: where it came from ("SMS from CUB", "Google Pay") and what it said. */
data class OriginalText(val label: String, val text: String)

/** One pending capture with whatever the user has already changed on it. */
data class CaptureRowUi(
    val capture: CapturedTransaction,
    /** Expense, Income or Transfer: the card's switch. */
    val type: String,
    val category: String?,
    /** The capture's own Account: From for a debit Transfer, To for a credit one. */
    val accountId: Long?,
    /** A Transfer's other Account: To for a debit, From for a credit. Null for anything else. */
    val otherAccountId: Long? = null,
    val band: ConfidenceBand,
    val why: String?,
    /** The merchant or payee as the bank wrote it, else "Payment" or "Money received". Never the Description. */
    val title: String,
    /** What the user typed so far: their own words, blank until they do (ADR-0014). */
    val description: String = "",
    /** An optional longer note, such as a review of the place. Only the Evening log asks for it. */
    val remarks: String = "",
    val categoryPickedByUser: Boolean = false,
    val alwaysUse: Boolean = false,
    /** The Account was guessed from the source app; no alias is saved until Confirm. */
    val accountIsGuess: Boolean = false,
    /**
     * The Transaction already in the Ledger this capture probably repeats (#125): the card asks
     * "Already in your Ledger?" and offers Same one and Add anyway instead of Confirm.
     */
    val match: ExpenseRecord? = null,
    /**
     * A Suggested Transfer (#143): this row is the debit, and [transferPartner] the waiting credit
     * that looks like its other half. One row stands for both: Confirm Transfer saves one Transfer
     * from this row's Account to the partner's and resolves both, and Split shows them apart again.
     */
    val transferPartner: CaptureRowUi? = null,
    /** Every Alert the capture was read from, in the order they arrived (ADR-0012). */
    val originals: List<OriginalText> = emptyList(),
    /** Optional Transaction split configured by the user on this Expense card before Confirm. */
    val splitDraft: SplitDraft? = null,
    /**
     * An unsettled split share that this waiting CREDIT capture likely repays (ADR-0013): the card
     * offers a one-tap "Mark paid" action that deducts the split Expense without adding Income.
     */
    val splitRepayment: SplitRepaymentMatch? = null
) {
    val isTransferSuggestion: Boolean get() = transferPartner != null

    /** Merged from several Alerts, so Not the same payment can split it back. */
    val isMerged: Boolean get() = originals.size > 1

    val isIncome: Boolean get() = type == TransactionType.INCOME
    val isTransfer: Boolean get() = type == TransactionType.TRANSFER

    /** The bank's direction, which a Transfer never flips: a debit leaves the capture's Account. */
    val isDebit: Boolean get() = capture.direction != "CREDIT"

    /** An Expense or Income without a Description the user typed can't be confirmed (ADR-0014). */
    val needsDescription: Boolean get() = !isTransferSuggestion && DescriptionRule.isMissing(type, description)

    /** How the Undo snackbar names it: what the user called it, else the merchant. */
    val confirmedAs: String get() = description.trim().ifEmpty { title }

    val canConfirm: Boolean
        get() = !needsDescription && when {
            transferPartner != null -> accountId != null && transferPartner.accountId != null && transferPartner.accountId != accountId
            isTransfer -> accountId != null && otherAccountId != null && otherAccountId != accountId
            else -> accountId != null && !category.isNullOrBlank()
        }

    /** Only a capture with a merchant can have a rule saved for it. */
    val canOfferAlwaysUse: Boolean
        get() = !capture.merchantNorm.isNullOrBlank() && if (isTransfer) otherAccountId != null else !category.isNullOrBlank()

    /**
     * Safe to confirm in bulk: a High-confidence guess (only a saved rule is one, ADR-0010) whose
     * outcome and Account are both known, the Account not merely guessed, and that isn't possibly a
     * Transaction already logged, which only the user can decide.
     */
    val isBulkCandidate: Boolean get() = band == ConfidenceBand.HIGH && isReady && !isTransferSuggestion

    /**
     * To review's Ready filter: a Category and a typed Description (or a Transfer's other Account),
     * a real Account, not a guessed one, and no Transaction in the Ledger it may repeat. Everything
     * else Needs a pick.
     */
    val isReady: Boolean get() = canConfirm && !accountIsGuess && match == null && splitRepayment == null && transferPartner?.accountIsGuess != true

    /** What Confirm saves; null while something is still missing. */
    fun toEdits(): CaptureEdits? {
        if (!canConfirm) return null
        transferPartner?.let { credit ->
            return CaptureEdits(
                type = TransactionType.TRANSFER,
                category = TransactionType.TRANSFER,
                accountId = accountId ?: return null,
                description = description.trim(),
                otherAccountId = credit.accountId,
                pairCaptureId = credit.capture.id,
                // Typed before the other half arrived and made this a Suggested Transfer.
                remarks = remarks.trim()
            )
        }
        return CaptureEdits(
            type = type,
            category = if (isTransfer) TransactionType.TRANSFER else category.orEmpty(),
            accountId = accountId ?: return null,
            description = description.trim(),
            alwaysUse = alwaysUse,
            otherAccountId = otherAccountId.takeIf { isTransfer },
            remarks = remarks.trim(),
            splitDraft = splitDraft.takeIf { type == TransactionType.EXPENSE }
        )
    }
}

/** What the user changed on a card before deciding. */
data class CaptureRowEdit(
    val type: String? = null,
    val category: String? = null,
    val accountId: Long? = null,
    val otherAccountId: Long? = null,
    val alwaysUse: Boolean = false,
    val description: String? = null,
    val remarks: String? = null,
    val splitDraft: SplitDraft? = null
)

object CaptureRows {

    /** The type a capture starts on: its suggestion, else what the bank's direction implies. */
    fun suggestedType(capture: CapturedTransaction): String =
        capture.suggestedType ?: if (capture.direction == "CREDIT") TransactionType.INCOME else TransactionType.EXPENSE

    /**
     * The card for [capture]. A suggestion only applies while the card is on the suggested type: a
     * switched card starts without a Category or other Account. [knownAccountIds] drops a suggested
     * other Account, or a guessed Account, that has since been deleted.
     *
     * A field the user touched ([edit]) keeps their value however often the capture is guessed
     * again; every other field shows the latest guess. The Description has none: it starts blank.
     */
    fun build(
        capture: CapturedTransaction,
        edit: CaptureRowEdit?,
        knownAccountIds: Set<Long>,
        why: String? = CaptureTrace.parse(capture.traceJson).whyText,
        match: ExpenseRecord? = null,
        /** The capture's Alerts; none known means the one its own columns describe. */
        alerts: List<CaptureAlert> = emptyList(),
        /** Unsettled split share this waiting CREDIT capture likely repays. */
        splitRepayment: SplitRepaymentMatch? = null
    ): CaptureRowUi {
        val trace = CaptureTrace.parse(capture.traceJson)
        val suggested = suggestedType(capture)
        val type = edit?.type ?: suggested
        val onSuggestedType = type == suggested
        val isTransfer = type == TransactionType.TRANSFER
        val suggestedOther = capture.suggestedToAccountId?.takeIf { it in knownAccountIds }
        val category = if (isTransfer) null else edit?.category ?: capture.suggestedCategory.takeIf { onSuggestedType }
        val otherAccountId = if (isTransfer) edit?.otherAccountId ?: suggestedOther.takeIf { onSuggestedType } else null
        val pickedByUser = edit?.category != null || edit?.otherAccountId != null
        val hasSuggestion = onSuggestedType && (capture.suggestedCategory != null || suggestedOther != null)
        val guessedAccount = trace.guessedAccountId
            ?.takeIf { edit?.accountId == null && capture.accountId == null && it in knownAccountIds }
        return CaptureRowUi(
            capture = capture,
            type = type,
            category = category,
            accountId = edit?.accountId ?: capture.accountId ?: guessedAccount,
            otherAccountId = otherAccountId,
            // Picking an outcome yourself is a decision, so it no longer needs a second look.
            band = when {
                pickedByUser -> ConfidenceBand.HIGH
                else -> ConfidenceBand.of(capture.confidence, hasSuggestion)
            },
            why = why.takeIf { onSuggestedType },
            title = capture.displayTitle(),
            description = edit?.description.orEmpty(),
            remarks = edit?.remarks.orEmpty(),
            categoryPickedByUser = pickedByUser,
            alwaysUse = edit?.alwaysUse ?: false,
            accountIsGuess = guessedAccount != null,
            match = match,
            originals = alerts.map { OriginalText(AlertSource.of(it.source, it.sender).label, it.rawText) }
                .ifEmpty { listOf(OriginalText(AlertSource.of(capture.sources.substringBefore(','), capture.sender).label, capture.rawText)) },
            splitDraft = edit?.splitDraft.takeIf { type == TransactionType.EXPENSE },
            splitRepayment = splitRepayment
        )
    }

    /**
     * The user picked [category] while the card was on [type]: pins that type too, so a later
     * re-guess that changes the suggested type can't switch the card away and hide the pick.
     */
    fun pickCategory(edit: CaptureRowEdit, type: String?, category: String): CaptureRowEdit =
        edit.copy(type = edit.type ?: type, category = category)

    /** The user picked a Transfer's other Account while the card was on [type]; pins it like [pickCategory]. */
    fun pickOtherAccount(edit: CaptureRowEdit, type: String?, accountId: Long): CaptureRowEdit =
        edit.copy(type = edit.type ?: type, otherAccountId = accountId)

    /** Switching the type forgets the Category and other Account picked for the old one. */
    fun switchType(edit: CaptureRowEdit, type: String): CaptureRowEdit =
        edit.copy(type = type, category = null, otherAccountId = null, splitDraft = edit.splitDraft.takeIf { type == TransactionType.EXPENSE })
}
