package com.issaczerubbabel.ledgar.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DescriptionRuleTest {

    @Test
    fun anExpenseOrIncomeNeedsADescription() {
        listOf(TransactionType.EXPENSE, TransactionType.INCOME).forEach { type ->
            assertTrue(type, DescriptionRule.isMissing(type, ""))
            assertFalse(type, DescriptionRule.isMissing(type, "Masala dosa"))
        }
    }

    @Test
    fun whitespaceIsNotADescription() {
        assertTrue(DescriptionRule.isMissing(TransactionType.EXPENSE, "  \n\t"))
    }

    @Test
    fun aTransferOrBalanceAdjustmentNeedsNone() {
        assertFalse(DescriptionRule.isMissing(TransactionType.TRANSFER, ""))
        assertFalse(DescriptionRule.isMissing(TransactionType.ADJUSTMENT, ""))
    }
}
