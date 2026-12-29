package com.issaczerubbabel.ledgar.viewmodel

import com.issaczerubbabel.ledgar.capture.CaptureTrace
import com.issaczerubbabel.ledgar.capture.categorize.ConfidenceBand
import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.util.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureRowsGuessesTest {

    private fun captureRow(capture: CapturedTransaction, edit: CaptureRowEdit?) =
        CaptureRows.build(capture, edit, knownAccountIds = setOf(3L, 7L, 9L))

    private fun capture(
        category: String? = "Food",
        confidence: Double = 0.8,
        trace: CaptureTrace = CaptureTrace("R2", "You picked Food for this 4 of 5 times"),
        accountId: Long? = null
    ) = CapturedTransaction(
        id = 1, sources = "NOTIF", sender = "HDFC Bank", rawText = "", rawHash = "h", capturedAt = 0, txnTime = 0,
        amount = 80.0, direction = "DEBIT", channel = "UPI", merchantRaw = "OFFICE CANTEEN", merchantNorm = "OFFICE CANTEEN",
        accountId = accountId, suggestedType = "Expense", suggestedCategory = category, confidence = confidence,
        decidedBy = trace.rule, traceJson = trace.toJson()
    )

    @Test
    fun aCardShowsItsMerchantAndAnEmptyDescription() {
        val row = captureRow(capture(accountId = 3L), edit = null)

        assertEquals("OFFICE CANTEEN", row.title)
        assertEquals("", row.description)
        assertTrue(row.needsDescription)
        assertFalse("nothing confirms without the user's own words", row.canConfirm)
        assertEquals("R2 · You picked Food for this 4 of 5 times", row.why)
        assertEquals(ConfidenceBand.CHECK, row.band)
    }

    @Test
    fun typingADescriptionLeavesTheMerchantsNameAlone() {
        val row = captureRow(capture(accountId = 3L), CaptureRowEdit(description = " Masala dosa "))

        assertEquals("OFFICE CANTEEN", row.title)
        assertTrue(row.canConfirm)
        assertEquals("Masala dosa", row.toEdits()!!.description)
        assertEquals("Masala dosa", row.confirmedAs)
    }

    @Test
    fun withoutAMerchantTheCardSaysPaymentOrMoneyReceived() {
        val unnamed = capture().copy(merchantRaw = null, merchantNorm = null)

        assertEquals("Payment", captureRow(unnamed, edit = null).title)
        assertEquals("Money received", captureRow(unnamed.copy(suggestedType = TransactionType.INCOME), edit = null).title)
    }

    @Test
    fun reguessingChangesOnlyTheFieldsTheUserHasNotTouched() {
        val edit = CaptureRowEdit(category = "Snacks")
        val before = captureRow(capture(), edit)
        // A Confirm elsewhere re-guessed this capture's Category.
        val reguessed = capture(category = "Groceries", trace = CaptureTrace("R2", "x"))

        val after = captureRow(reguessed, edit)

        assertEquals("Snacks", before.category)
        assertEquals("Snacks", after.category)
        assertTrue(after.categoryPickedByUser)

        val typed = captureRow(reguessed, CaptureRowEdit(description = "Biscuits"))
        assertEquals("Groceries", typed.category)
        assertEquals("Biscuits", typed.description)
    }

    @Test
    fun aTransferTheUserPickedSurvivesAReguess() {
        val edit = CaptureRows.switchType(CaptureRowEdit(), TransactionType.TRANSFER).copy(otherAccountId = 9L)
        val reguessed = capture(category = "Snacks", trace = CaptureTrace("R2", "x"))

        val row = captureRow(reguessed, edit)

        assertEquals(TransactionType.TRANSFER, row.type)
        assertNull(row.category)
        assertEquals(9L, row.otherAccountId)
        assertTrue(row.categoryPickedByUser)
    }

    @Test
    fun aGuessedAccountFillsTheCardButIsNeverEnoughForBulk() {
        val rule = CaptureTrace("R1", "Saved rule for this merchant", guessedAccountId = 7L)
        val row = captureRow(capture(confidence = 0.98, trace = rule), CaptureRowEdit(description = "Lunch"))

        assertEquals(7L, row.accountId)
        assertTrue(row.accountIsGuess)
        assertTrue(row.canConfirm)
        assertEquals(ConfidenceBand.HIGH, row.band)
        assertFalse(row.isBulkCandidate)

        val picked = captureRow(capture(confidence = 0.98, trace = rule), CaptureRowEdit(accountId = 9L, description = "Lunch"))
        assertEquals(9L, picked.accountId)
        assertFalse(picked.accountIsGuess)
        assertTrue(picked.isBulkCandidate)
    }

    @Test
    fun aKnownAccountIsNeverReplacedByAGuess() {
        val row = captureRow(capture(trace = CaptureTrace(guessedAccountId = 7L), accountId = 3L), edit = null)

        assertEquals(3L, row.accountId)
        assertFalse(row.accountIsGuess)
    }

}
