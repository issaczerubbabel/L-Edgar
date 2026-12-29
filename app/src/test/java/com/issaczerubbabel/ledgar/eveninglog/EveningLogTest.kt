package com.issaczerubbabel.ledgar.eveninglog

import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.util.TransactionType
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowEdit
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowUi
import com.issaczerubbabel.ledgar.viewmodel.CaptureRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The Evening log's rules (#207), with a fixed day and a zone that isn't UTC. */
class EveningLogTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.parse("2026-12-29")
    private var nextId = 1L

    private fun row(
        at: String,
        edit: CaptureRowEdit? = null,
        category: String? = "Food",
        accountId: Long? = HDFC,
        direction: String = "DEBIT",
        merchant: String? = "OFFICE CANTEEN"
    ): CaptureRowUi {
        val time = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()
        val capture = CapturedTransaction(
            id = nextId++, sources = "NOTIF", sender = "HDFC Bank", rawText = "", rawHash = "h$nextId", capturedAt = time, txnTime = time,
            amount = 80.0, direction = direction, channel = "UPI", merchantRaw = merchant, merchantNorm = merchant, accountId = accountId,
            suggestedType = if (direction == "CREDIT") TransactionType.INCOME else TransactionType.EXPENSE, suggestedCategory = category, confidence = 0.98
        )
        return CaptureRows.build(capture, edit, knownAccountIds = setOf(HDFC, CUB))
    }

    private fun ids(rows: List<CaptureRowUi>) = rows.map { it.capture.id }

    // --- order ---

    @Test
    fun todayComesFirstInTheOrderItHappenedThenOlderDays() {
        val dinner = row("2026-12-29T20:30")
        val monday = row("2026-12-28T09:00")
        val breakfast = row("2026-12-29T08:15")
        val sunday = row("2026-12-27T13:00")
        // 00:30 in India is still the day before in UTC.
        val midnight = row("2026-12-29T00:30")

        assertEquals(
            ids(listOf(midnight, breakfast, dinner, monday, sunday)),
            ids(EveningLog.queue(listOf(dinner, monday, breakfast, sunday, midnight), later = emptyList(), zone = zone))
        )
    }

    @Test
    fun laterSendsAPaymentToTheEndStillWaiting() {
        val a = row("2026-12-29T08:00")
        val b = row("2026-12-29T13:00")
        val c = row("2026-12-28T13:00")
        val all = listOf(a, b, c)

        var later = EveningLog.putOff(emptyList(), a.capture.id)
        assertEquals(ids(listOf(b, c, a)), ids(EveningLog.queue(all, later, zone)))

        later = EveningLog.putOff(later, b.capture.id)
        assertEquals("behind the one put off before it", ids(listOf(c, a, b)), ids(EveningLog.queue(all, later, zone)))

        later = EveningLog.putOff(EveningLog.putOff(later, c.capture.id), a.capture.id)
        assertEquals("put off twice goes behind the rest again", ids(listOf(b, c, a)), ids(EveningLog.queue(all, later, zone)))
    }

    @Test
    fun aPaymentResolvedElsewhereLeavesTheQueueEvenIfItWasPutOff() {
        val a = row("2026-12-29T08:00")
        val b = row("2026-12-29T13:00")

        assertEquals(ids(listOf(b)), ids(EveningLog.queue(listOf(b), later = listOf(a.capture.id), zone = zone)))
    }

    // --- what a payment needs ---

    @Test
    fun nextNeedsADescriptionAndACategory() {
        assertEquals(listOf(PaymentNeed.DESCRIPTION), EveningLog.needs(row("2026-12-29T08:00")))
        assertEquals(listOf(PaymentNeed.DESCRIPTION, PaymentNeed.CATEGORY), EveningLog.needs(row("2026-12-29T08:00", category = null)))
        assertEquals(listOf(PaymentNeed.DESCRIPTION), EveningLog.needs(row("2026-12-29T08:00", CaptureRowEdit(description = "  "))))
        assertEquals(emptyList<PaymentNeed>(), EveningLog.needs(row("2026-12-29T08:00", CaptureRowEdit(description = "Masala dosa"))))
    }

    @Test
    fun remarksAreSavedWithThePayment() {
        val row = row("2026-12-29T08:00", CaptureRowEdit(description = "Masala dosa", remarks = " Crisp, go again "))

        assertEquals("Crisp, go again", row.toEdits()!!.remarks)
    }

    @Test
    fun aPaymentThatNeedsAnotherDecisionSaysSo() {
        assertNull(EveningLog.blockedReason(row("2026-12-29T08:00")))
        assertNotNull(EveningLog.blockedReason(row("2026-12-29T08:00", accountId = null)))
        assertNotNull(EveningLog.blockedReason(row("2026-12-29T08:00", CaptureRowEdit(type = TransactionType.TRANSFER))))
    }

    // --- what it says ---

    @Test
    fun aPaymentReadsAsOneSentence() {
        assertSame("OFFICE CANTEEN, ₹80, Today, 1:05 PM, 3 left", EveningLog.spoken(row("2026-12-29T13:05"), 3, today, zone))
        assertSame(
            "Money received, ₹80 received, Yesterday, 9:00 AM, 1 left",
            EveningLog.spoken(row("2026-12-28T09:00", direction = "CREDIT", merchant = null), 1, today, zone)
        )
        assertSame("Fri 25 Dec, 8:30 PM", EveningLog.whenText(row("2026-12-25T20:30"), today, zone))
    }

    /** The phone's locale decides between "PM" and "pm". */
    private fun assertSame(expected: String, actual: String) = assertEquals(expected.lowercase(), actual.lowercase())

    private companion object {
        const val HDFC = 1L
        const val CUB = 2L
    }
}
