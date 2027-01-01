package com.issaczerubbabel.ledgar.eveninglog

import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.data.local.entity.ExpenseRecord
import com.issaczerubbabel.ledgar.util.formatRupeesExact
import com.issaczerubbabel.ledgar.viewmodel.CaptureInbox
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowUi
import com.issaczerubbabel.ledgar.viewmodel.CaptureRows
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a waiting payment still needs from the user before Next can save it. */
enum class PaymentNeed(val message: String) {
    DESCRIPTION("Needed to save. What was this?"),
    CATEGORY("Pick a Category"),
    ACCOUNT("Pick the Account"),
    OTHER_ACCOUNT("Pick the other Account")
}

/** What the sheet asks about a payment before anything else. */
enum class PaymentQuestion {
    /** Nothing special: describe it. A Transfer the user or a Merchant rule chose is one too. */
    DESCRIBE,

    /** It looks like a Transaction already in the Ledger: Same one, or Add anyway. */
    ALREADY_LOGGED,

    /** It looks like a friend paying back a Split: Mark paid, or Add as income. */
    SPLIT_REPAYMENT,

    /** Two waiting payments that look like one Transfer between the user's own Accounts. */
    SUGGESTED_TRANSFER
}

/**
 * The Evening log's rules (CONTEXT.md, ADR-0014), all pure: which waiting payment comes next, what
 * it still needs, and what the sheet says. The waiting payments are To review's own rows.
 */
object EveningLog {

    /**
     * The payments still to describe, the current one first: the newest day first and, within a
     * day, in the order they happened, so a day reads from morning to night. Payments put off with
     * Later ([later], oldest first) go to the end in that order, still waiting.
     */
    fun queue(rows: List<CaptureRowUi>, later: List<Long>, zone: ZoneId): List<CaptureRowUi> {
        val (putOff, next) = rows.partition { it.capture.id in later }
        return next.sortedWith(compareByDescending<CaptureRowUi> { CaptureInbox.dayOf(it, zone) }.thenBy { it.capture.txnTime }) +
            putOff.sortedBy { later.indexOf(it.capture.id) }
    }

    /** How many payments [captures] are, as the sheet counts them: a Suggested Transfer's two halves are one. */
    fun count(captures: List<CapturedTransaction>): Int =
        CaptureInbox.withTransferSuggestions(captures.map { CaptureRows.build(it, edit = null, knownAccountIds = emptySet()) }).size

    /** Putting [captureId] off again moves it behind the others already put off. */
    fun putOff(later: List<Long>, captureId: Long): List<Long> = later - captureId + captureId

    /** [addAnyway]: the user already said it is a payment of its own, so all that's left is to describe it. */
    fun question(row: CaptureRowUi, addAnyway: Boolean): PaymentQuestion = when {
        row.isTransferSuggestion -> PaymentQuestion.SUGGESTED_TRANSFER
        addAnyway -> PaymentQuestion.DESCRIBE
        row.match != null -> PaymentQuestion.ALREADY_LOGGED
        row.splitRepayment != null -> PaymentQuestion.SPLIT_REPAYMENT
        else -> PaymentQuestion.DESCRIBE
    }

    /**
     * What Next would refuse [row] for, the first being the one to ask for. Empty when it can be
     * saved. A guessed Account is only a suggestion, so it still needs the user's tap.
     */
    fun needs(row: CaptureRowUi): List<PaymentNeed> {
        val partner = row.transferPartner
        val otherMissing = when {
            partner != null -> partner.accountId == null || partner.accountIsGuess || partner.accountId == row.accountId
            row.isTransfer -> row.otherAccountId == null || row.otherAccountId == row.accountId
            else -> false
        }
        return listOfNotNull(
            PaymentNeed.DESCRIPTION.takeIf { row.needsDescription },
            PaymentNeed.CATEGORY.takeIf { partner == null && !row.isTransfer && row.category.isNullOrBlank() },
            PaymentNeed.ACCOUNT.takeIf { row.accountId == null || row.accountIsGuess },
            PaymentNeed.OTHER_ACCOUNT.takeIf { otherMissing }
        )
    }

    /** The payment's name in the sheet: a Suggested Transfer is two of them, so neither merchant. */
    fun titleOf(row: CaptureRowUi): String = if (row.isTransferSuggestion) "Transfer between your accounts?" else row.title

    /** The logged Transaction a payment may repeat: "Dinner · Food · HDFC Savings · 14 Nov". */
    fun matchText(match: ExpenseRecord, accountNames: Map<Long, String>): String = listOfNotNull(
        match.description.ifBlank { null },
        match.category,
        match.accountId?.let { accountNames[it] },
        runCatching { LocalDate.parse(match.date).format(DAY) }.getOrNull()
    ).joinToString(" · ")

    /** "3 left", counting the one shown. */
    fun leftText(count: Int): String = "$count left"

    /** When the payment happened: "Today, 1:05 PM", "Fri 12 Nov, 8:30 PM". */
    fun whenText(row: CaptureRowUi, today: LocalDate, zone: ZoneId): String =
        CaptureInbox.dayTitle(CaptureInbox.dayOf(row, zone), today) + ", " +
            Instant.ofEpochMilli(row.capture.txnTime).atZone(zone).format(TIME)

    /** The payment as TalkBack reads it: "Office Canteen, ₹80, Today, 1:05 PM, 3 left". */
    fun spoken(row: CaptureRowUi, left: Int, today: LocalDate, zone: ZoneId): String = listOf(
        titleOf(row),
        formatRupeesExact(row.capture.amount) + if (row.isDebit) "" else " received",
        whenText(row, today, zone),
        leftText(left)
    ).joinToString(", ")

    private val DAY = DateTimeFormatter.ofPattern("d MMM")
    private val TIME = DateTimeFormatter.ofPattern("h:mm a")
}
