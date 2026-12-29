package com.issaczerubbabel.ledgar.capture

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.issaczerubbabel.ledgar.capture.categorize.Categorization
import com.issaczerubbabel.ledgar.capture.source.AlertSource

/**
 * What the predictor decided for a Captured transaction, kept in its `traceJson`: the step that
 * chose the Category and why, and an Account guessed from the source app. Only guesses live here, plus [splitFromTransfer] and [keptApartFrom]; what the user
 * changes on a card stays in the inbox until Confirm, so re-guessing this never overwrites a user's choice.
 *
 * Built and read with Gson's tree API rather than reflection, so R8 can't break it.
 */
data class CaptureTrace(
    val rule: String? = null,
    val why: String? = null,
    val unmappedCanonical: String? = null,
    val guessedAccountId: Long? = null,
    /**
     * The user split this capture out of a Suggested Transfer, so it is never suggested as one
     * again. The one decision kept here rather than in the inbox, so it survives a restart without a
     * migration; re-guessing carries it over (see [withGuesses]).
     */
    val splitFromTransfer: Boolean = false,
    /**
     * The Alert sources the user said are "Not the same payment" as this capture, so an Alert from
     * one of them never merges into it (ADR-0012). Kept across re-guesses like [splitFromTransfer].
     */
    val keptApartFrom: Set<AlertSource> = emptySet()
) {
    /** What the card says decided the Category, such as "R2 · You picked Food for this 4 of 5 times". */
    val whyText: String? get() = rule?.let { "$it · ${why.orEmpty()}" }

    fun toJson(): String = JsonObject().apply {
        rule?.let { addProperty("rule", it) }
        why?.let { addProperty("why", it) }
        unmappedCanonical?.let { addProperty("unmappedCanonical", it) }
        guessedAccountId?.let { addProperty("guessedAccountId", it) }
        if (splitFromTransfer) addProperty("split", true)
        if (keptApartFrom.isNotEmpty()) add("apart", JsonArray().apply { keptApartFrom.map { it.key }.sorted().forEach { add(it) } })
    }.toString()

    companion object {
        fun of(result: Categorization, guessedAccountId: Long?) = CaptureTrace(
            rule = result.decidedBy,
            why = result.why,
            unmappedCanonical = result.unmappedCanonical,
            guessedAccountId = guessedAccountId
        )

        /** An empty trace for a missing or unreadable one. Older ones may also hold Description guesses, ignored since ADR-0014. */
        fun parse(json: String?): CaptureTrace {
            if (json.isNullOrBlank()) return CaptureTrace()
            val obj = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return CaptureTrace()
            fun string(key: String) = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString
            return CaptureTrace(
                rule = string("rule"),
                why = string("why"),
                unmappedCanonical = string("unmappedCanonical"),
                guessedAccountId = runCatching { obj.get("guessedAccountId")?.takeIf { it.isJsonPrimitive }?.asLong }.getOrNull(),
                splitFromTransfer = runCatching { obj.get("split")?.takeIf { it.isJsonPrimitive }?.asBoolean }.getOrNull() == true,
                keptApartFrom = obj.get("apart")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.let(AlertSource::fromKey) }
                    .orEmpty().toSet()
            )
        }
    }
}
