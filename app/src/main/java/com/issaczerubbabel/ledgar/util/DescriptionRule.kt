package com.issaczerubbabel.ledgar.util

/**
 * Which new Transactions need a Description (ADR-0014): every Expense and Income, in the user's own
 * words. A Transfer or Balance adjustment already says what it is. It applies only to a Transaction
 * the user is adding or confirming: edits, Repeating transactions, Posted Trips and imports are never blocked.
 */
object DescriptionRule {

    fun isNeeded(type: String): Boolean = type == TransactionType.EXPENSE || type == TransactionType.INCOME

    fun isMissing(type: String, description: String): Boolean = isNeeded(type) && description.isBlank()
}
