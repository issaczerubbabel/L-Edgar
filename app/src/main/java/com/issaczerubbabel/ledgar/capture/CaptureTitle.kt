package com.issaczerubbabel.ledgar.capture

import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.util.TransactionType

/**
 * The name shown for a capture: its merchant or payee as the bank wrote it, else a plain fallback.
 * Only a label: the Description is always the user's own words (ADR-0014), never this.
 */
fun CapturedTransaction.displayTitle(): String =
    merchantRaw?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (suggestedType == TransactionType.INCOME) "Money received" else "Payment"
