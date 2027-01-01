package com.issaczerubbabel.ledgar.eveninglog

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Why the prompt is being looked at. */
enum class PromptEvent {
    /** The evening alarm, or one of the hourly ones after it. */
    ALARM,

    /** The user swiped it away: Android 14 and later allow that even for an ongoing notification. */
    SWIPED,

    /** The number waiting changed, or the phone or the app restarted. */
    REFRESH
}

/**
 * What the prompt is decided from. [waiting] counts every unresolved payment, including the
 * [offeringUndo] ones already dealt with but still within their Undo. [isOpen]: an evening's prompt
 * was shown and payments have waited ever since, possibly for days.
 */
data class PromptState(
    val event: PromptEvent,
    val waiting: Int,
    val offeringUndo: Int,
    val loggedToday: Boolean,
    val isOpen: Boolean
)

sealed interface PromptAction {
    /** "[count] payments to describe". It stays until none are. */
    data class Ask(val count: Int, val sound: Boolean) : PromptAction

    /** Nothing was captured or logged today: ask once, and let it be swiped away. */
    data object AskAboutCash : PromptAction

    /** Take it off the screen for now, but keep it open: the last payment can still be undone. */
    data object Hide : PromptAction

    /** Everything is dealt with: the prompt is over until the next evening. */
    data object Close : PromptAction

    data object Nothing : PromptAction
}

/** When the Evening log's prompt shows, sounds, stays quiet and goes. All pure (ADR-0014). */
object EveningPrompt {

    /**
     * Once open, the prompt follows the payments still waiting, whatever day it is, and a payment
     * that arrives joins it. Only an alarm opens it, so one that arrives after it closed waits for
     * the next evening. It sounds only on an alarm, and only between [minuteOfDay] and midnight.
     */
    fun decide(state: PromptState, now: ZonedDateTime, minuteOfDay: Int): PromptAction {
        val left = state.waiting - state.offeringUndo
        val isAlarm = state.event == PromptEvent.ALARM
        // Not for an alarm caught up the next morning: that is no time to ask about the evening.
        val isEvening = now.hour * 60 + now.minute >= minuteOfDay
        return when {
            state.waiting <= 0 -> when {
                state.isOpen -> PromptAction.Close
                isAlarm && isEvening && !state.loggedToday -> PromptAction.AskAboutCash
                else -> PromptAction.Nothing
            }
            !state.isOpen && !isAlarm -> PromptAction.Nothing
            left <= 0 -> PromptAction.Hide
            else -> PromptAction.Ask(left, sound = isAlarm && isEvening)
        }
    }

    /**
     * The next alarm strictly after [now]: while the prompt [isOpen], an hour after the last one
     * until midnight, else the next [minuteOfDay] (0..1439) on the clock in [zone]. The time is
     * built as a local one before the zone is applied, so a DST change moves the instant, not the
     * time the user picked.
     */
    fun nextAlarm(now: Instant, minuteOfDay: Int, zone: ZoneId, isOpen: Boolean): Instant {
        val here = now.atZone(zone)
        val today = here.toLocalDate()
        val evening = today.atStartOfDay().plusMinutes(minuteOfDay.toLong())
        if (evening.atZone(zone).isAfter(here)) return evening.atZone(zone).toInstant()
        if (isOpen) {
            generateSequence(evening.plusHours(1)) { it.plusHours(1) }
                .takeWhile { it.toLocalDate() == today }
                .firstOrNull { it.atZone(zone).isAfter(here) }
                ?.let { return it.atZone(zone).toInstant() }
        }
        return evening.plusDays(1).atZone(zone).toInstant()
    }

    /** No amount or name: some phones show a notification in full on the lock screen. */
    fun title(count: Int): String = if (count == 1) "1 payment to describe" else "$count payments to describe"

    const val TEXT = "Tap to say what each one was. This stays until you're done."
    const val CASH_TITLE = "Nothing logged today"
    const val CASH_TEXT = "Paid for anything in cash?"
}
