package com.issaczerubbabel.ledgar.capture.categorize

import com.issaczerubbabel.ledgar.data.local.entity.MerchantRule
import com.issaczerubbabel.ledgar.data.local.entity.MerchantRuleOrigin
import com.issaczerubbabel.ledgar.util.TransactionType

sealed interface RuleChange {
    data object None : RuleChange
    data class Upsert(val rule: MerchantRule) : RuleChange
}

/**
 * How a Confirm changes the saved Merchant rule for that merchant and direction: three identical
 * outcomes in a row earn a LEARNED rule, and two overrides in a row end it: it goes back to being a
 * Candidate for the new outcome, which is never matched. An outcome is the
 * type plus its Category, or plus the other Account for a Transfer. A USER rule (set with "Always
 * use this") never has its outcome changed automatically.
 *
 * A rule's description is a name the user gave the merchant before ADR-0014. It is never shown or
 * changed any more, only kept, because [HistoryMatch] still finds past Transactions by it.
 */
object MerchantRuleLearner {

    const val CONFIRMATIONS_TO_LEARN = 3
    const val OVERRIDES_TO_END = 2

    /**
     * [finalCategory] is ignored for a Transfer, whose rule stores "Transfer" and [toAccountId]: the
     * Transfer's other Account (To for a debit, From for a credit).
     */
    fun onConfirmed(
        existing: MerchantRule?,
        merchantNorm: String,
        direction: String,
        type: String,
        finalCategory: String,
        alwaysUse: Boolean,
        now: Long,
        toAccountId: Long? = null
    ): RuleChange {
        if (merchantNorm.isBlank()) return RuleChange.None
        val isTransfer = type == TransactionType.TRANSFER
        val category = if (isTransfer) TransactionType.TRANSFER else finalCategory
        val otherAccountId = if (isTransfer) toAccountId else null
        val description = existing?.description

        if (alwaysUse) {
            return RuleChange.Upsert(
                MerchantRule(
                    merchantNorm = merchantNorm,
                    direction = direction,
                    category = category,
                    type = type,
                    defaultAccountId = existing?.defaultAccountId,
                    origin = MerchantRuleOrigin.USER,
                    hitCount = (existing?.hitCount ?: 0) + 1,
                    streak = 0,
                    updatedAt = now,
                    description = description,
                    toAccountId = otherAccountId
                )
            )
        }

        fun candidate(hits: Int) = MerchantRule(
            merchantNorm = merchantNorm,
            direction = direction,
            category = category,
            type = type,
            origin = MerchantRuleOrigin.CANDIDATE,
            hitCount = hits,
            streak = 1,
            updatedAt = now,
            description = description,
            toAccountId = otherAccountId
        )

        if (existing == null) return RuleChange.Upsert(candidate(hits = 1))
        if (existing.origin == MerchantRuleOrigin.USER) return RuleChange.None

        val agrees = existing.type == type && if (isTransfer) {
            existing.toAccountId == otherAccountId
        } else {
            existing.category.equals(category, ignoreCase = true)
        }
        val hits = existing.hitCount + 1

        return when (existing.origin) {
            MerchantRuleOrigin.LEARNED -> when {
                agrees -> RuleChange.Upsert(existing.copy(hitCount = hits, streak = 0, updatedAt = now))
                existing.streak + 1 < OVERRIDES_TO_END ->
                    RuleChange.Upsert(existing.copy(streak = existing.streak + 1, updatedAt = now))
                else -> RuleChange.Upsert(candidate(hits = hits))
            }
            else -> { // CANDIDATE
                if (!agrees) {
                    RuleChange.Upsert(candidate(hits = hits))
                } else if (existing.streak + 1 >= CONFIRMATIONS_TO_LEARN) {
                    RuleChange.Upsert(
                        existing.copy(origin = MerchantRuleOrigin.LEARNED, hitCount = hits, streak = 0, updatedAt = now)
                    )
                } else {
                    RuleChange.Upsert(existing.copy(hitCount = hits, streak = existing.streak + 1, updatedAt = now))
                }
            }
        }
    }
}
