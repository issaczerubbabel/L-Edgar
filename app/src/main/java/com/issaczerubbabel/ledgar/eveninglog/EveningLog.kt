package com.issaczerubbabel.ledgar.eveninglog

import com.issaczerubbabel.ledgar.util.formatRupeesExact
import com.issaczerubbabel.ledgar.viewmodel.CaptureInbox
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowUi
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a waiting payment still needs from the user before Next can save it. */
enum class PaymentNeed(val message: String) {
    DESCRIPTION("Needed to save. What was this?"),
    CATEGORY("Pick a Category")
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

    /** Putting [captureId] off again moves it behind the others already put off. */
    fun putOff(later: List<Long>, captureId: Long): List<Long> = later - captureId + captureId

    /** What Next would refuse [row] for, the first being the one to ask for. Empty when it can be saved. */
    fun needs(row: CaptureRowUi): List<PaymentNeed> = listOfNotNull(
        PaymentNeed.DESCRIPTION.takeIf { row.needsDescription },
        PaymentNeed.CATEGORY.takeIf { !row.isTransfer && row.category.isNullOrBlank() }
    )

    /**
     * Why the sheet can't finish [row], or null when it can: it needs a decision only To review
     * offers so far. Later leaves it waiting there.
     */
    fun blockedReason(row: CaptureRowUi): String? = when {
        row.isTransferSuggestion || row.isTransfer -> "This looks like a Transfer. Finish it in To review."
        row.match != null -> "This may already be in your Ledger. Decide in To review."
        row.splitRepayment != null -> "This may repay a Split. Decide in To review."
        row.accountId == null || row.accountIsGuess -> "This needs an Account. Pick it in To review."
        else -> null
    }

    /** "3 left", counting the one shown. */
    fun leftText(count: Int): String = "$count left"

    /** When the payment happened: "Today, 1:05 PM", "Fri 12 Nov, 8:30 PM". */
    fun whenText(row: CaptureRowUi, today: LocalDate, zone: ZoneId): String =
        CaptureInbox.dayTitle(CaptureInbox.dayOf(row, zone), today) + ", " +
            Instant.ofEpochMilli(row.capture.txnTime).atZone(zone).format(TIME)

    /** The payment as TalkBack reads it: "Office Canteen, ₹80, Today, 1:05 PM, 3 left". */
    fun spoken(row: CaptureRowUi, left: Int, today: LocalDate, zone: ZoneId): String = listOf(
        row.title,
        formatRupeesExact(row.capture.amount) + if (row.isDebit) "" else " received",
        whenText(row, today, zone),
        leftText(left)
    ).joinToString(", ")

    private val TIME = DateTimeFormatter.ofPattern("h:mm a")
}
