package com.issaczerubbabel.ledgar.eveninglog

import com.issaczerubbabel.ledgar.capture.CaptureTrace
import com.issaczerubbabel.ledgar.capture.pair.SplitRepaymentMatch
import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.data.local.entity.ExpenseRecord
import com.issaczerubbabel.ledgar.util.TransactionType
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowEdit
import com.issaczerubbabel.ledgar.viewmodel.CaptureRowUi
import com.issaczerubbabel.ledgar.viewmodel.CaptureRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        merchant: String? = "OFFICE CANTEEN",
        trace: CaptureTrace? = null
    ): CaptureRowUi {
        val time = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()
        val capture = CapturedTransaction(
            id = nextId++, sources = "NOTIF", sender = "HDFC Bank", rawText = "", rawHash = "h$nextId", capturedAt = time, txnTime = time,
            amount = 80.0, direction = direction, channel = "UPI", merchantRaw = merchant, merchantNorm = merchant, accountId = accountId,
            suggestedType = if (direction == "CREDIT") TransactionType.INCOME else TransactionType.EXPENSE, suggestedCategory = category, confidence = 0.98,
            traceJson = trace?.toJson()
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
    fun remarksTypedBeforeTheOtherHalfArrivedAreSavedWithTheTransfer() {
        val pair = row("2026-12-29T08:00", CaptureRowEdit(remarks = " For the rent "))
            .copy(transferPartner = row("2026-12-29T09:00", accountId = CUB, direction = "CREDIT"))

        assertEquals("For the rent", pair.toEdits()!!.remarks)
    }

    @Test
    fun anUnknownOrGuessedAccountNeedsATapAndAKnownOneIsNotAskedAbout() {
        val described = CaptureRowEdit(description = "Masala dosa")
        assertEquals(listOf(PaymentNeed.ACCOUNT), EveningLog.needs(row("2026-12-29T08:00", described, accountId = null)))

        val guess = CaptureTrace(guessedAccountId = HDFC)
        val guessed = row("2026-12-29T08:00", described, accountId = null, trace = guess)
        assertEquals("shown", HDFC, guessed.accountId)
        assertEquals(listOf(PaymentNeed.ACCOUNT), EveningLog.needs(guessed))

        val picked = row("2026-12-29T08:00", described.copy(accountId = HDFC), accountId = null, trace = guess)
        assertEquals(emptyList<PaymentNeed>(), EveningLog.needs(picked))
    }

    @Test
    fun aTransferNeedsOnlyItsOtherAccount() {
        val transfer = CaptureRowEdit(type = TransactionType.TRANSFER)

        assertEquals(listOf(PaymentNeed.OTHER_ACCOUNT), EveningLog.needs(row("2026-12-29T08:00", transfer)))
        assertEquals(listOf(PaymentNeed.OTHER_ACCOUNT), EveningLog.needs(row("2026-12-29T08:00", transfer.copy(otherAccountId = HDFC))))
        assertEquals(emptyList<PaymentNeed>(), EveningLog.needs(row("2026-12-29T08:00", transfer.copy(otherAccountId = CUB))))
    }

    @Test
    fun aSuggestedTransferNeedsBothAccountsAndNoDescription() {
        fun suggested(creditAccount: Long?) = row("2026-12-29T08:00").copy(
            transferPartner = row("2026-12-29T09:00", accountId = creditAccount, direction = "CREDIT")
        )

        assertEquals(PaymentQuestion.SUGGESTED_TRANSFER, EveningLog.question(suggested(CUB), addAnyway = false))
        assertEquals(listOf(PaymentNeed.OTHER_ACCOUNT), EveningLog.needs(suggested(null)))
        assertEquals(listOf(PaymentNeed.OTHER_ACCOUNT), EveningLog.needs(suggested(HDFC)))
        assertEquals(emptyList<PaymentNeed>(), EveningLog.needs(suggested(CUB)))
    }

    @Test
    fun aPaymentAlreadyLoggedOrPayingBackASplitIsAskedAboutFirstAndAddAnywayStillNeedsADescription() {
        val matched = row("2026-12-29T08:00").copy(match = logged)
        val repayment = row("2026-12-29T08:00", direction = "CREDIT").copy(
            splitRepayment = SplitRepaymentMatch(
                shareId = 1, expenseId = 1, personName = "Ravi", amountPaise = 8_000,
                expenseDescription = "Dinner", expenseDate = "2026-12-28", category = "Food", nameMatched = true
            )
        )

        assertEquals(PaymentQuestion.ALREADY_LOGGED, EveningLog.question(matched, addAnyway = false))
        assertEquals(PaymentQuestion.SPLIT_REPAYMENT, EveningLog.question(repayment, addAnyway = false))
        listOf(matched, repayment).forEach {
            assertEquals(PaymentQuestion.DESCRIBE, EveningLog.question(it, addAnyway = true))
            assertEquals(listOf(PaymentNeed.DESCRIPTION), EveningLog.needs(it))
        }
        assertEquals("Dinner · Food · HDFC Savings · 28 Dec", EveningLog.matchText(logged, mapOf(HDFC to "HDFC Savings")))
    }

    private val logged = ExpenseRecord(
        id = 9, date = "2026-12-28", type = TransactionType.EXPENSE, category = "Food", description = "Dinner",
        amount = 80.0, accountId = HDFC, remarks = ""
    )

    /** The prompt stays until nothing waits, so nothing may be impossible to finish in the sheet. */
    @Test
    fun whateverIsMissingOncePickedNextCanSaveIt() {
        val bare = row("2026-12-29T08:00", category = null, accountId = null, merchant = null)
        assertEquals(listOf(PaymentNeed.DESCRIPTION, PaymentNeed.CATEGORY, PaymentNeed.ACCOUNT), EveningLog.needs(bare))

        val filled = row(
            "2026-12-29T08:00", CaptureRowEdit(description = "Auto", category = "Travel", accountId = CUB),
            category = null, accountId = null, merchant = null
        )
        assertEquals(emptyList<PaymentNeed>(), EveningLog.needs(filled))
        assertNotNull(filled.toEdits())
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
