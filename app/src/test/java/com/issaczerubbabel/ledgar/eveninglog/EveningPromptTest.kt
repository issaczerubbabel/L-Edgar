package com.issaczerubbabel.ledgar.eveninglog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** When the Evening log's prompt shows, sounds, stays quiet and goes (#209). */
class EveningPromptTest {

    private val india = ZoneId.of("Asia/Kolkata")
    private val halfPastNine = 21 * 60 + 30

    private fun at(time: String, zone: ZoneId = india): ZonedDateTime = LocalDateTime.parse(time).atZone(zone)

    private fun decide(
        event: PromptEvent,
        now: String = "2026-12-29T21:30",
        waiting: Int = 5,
        offeringUndo: Int = 0,
        loggedToday: Boolean = false,
        isOpen: Boolean = false
    ) = EveningPrompt.decide(PromptState(event, waiting, offeringUndo, loggedToday, isOpen), at(now), halfPastNine)

    // --- asking ---

    @Test
    fun theEveningAlarmAsksWithSoundEvenIfSomethingWasLoggedToday() {
        assertEquals(PromptAction.Ask(5, sound = true), decide(PromptEvent.ALARM))
        assertEquals(PromptAction.Ask(5, sound = true), decide(PromptEvent.ALARM, loggedToday = true))
    }

    @Test
    fun itSoundsAgainOnTheHourlyAlarmsButNotPastMidnight() {
        assertEquals(PromptAction.Ask(5, sound = true), decide(PromptEvent.ALARM, "2026-12-29T22:30", isOpen = true))
        assertEquals(PromptAction.Ask(5, sound = true), decide(PromptEvent.ALARM, "2026-12-29T23:59", isOpen = true))
        // An inexact alarm that slipped past midnight.
        assertEquals(PromptAction.Ask(5, sound = false), decide(PromptEvent.ALARM, "2026-12-30T00:04", isOpen = true))
    }

    @Test
    fun swipedAwayItComesStraightBackSilently() {
        assertEquals(PromptAction.Ask(5, sound = false), decide(PromptEvent.SWIPED, "2026-12-29T22:10", isOpen = true))
        assertEquals("the next day too", PromptAction.Ask(2, sound = false), decide(PromptEvent.SWIPED, "2026-12-30T11:00", waiting = 2, isOpen = true))
    }

    @Test
    fun theCountFollowsThePaymentsSilentlyWhileItIsOpen() {
        assertEquals(PromptAction.Ask(4, sound = false), decide(PromptEvent.REFRESH, waiting = 5, offeringUndo = 1, isOpen = true))
        assertEquals("one that arrives joins", PromptAction.Ask(6, sound = false), decide(PromptEvent.REFRESH, waiting = 6, isOpen = true))
        assertEquals("after a restart the next morning", PromptAction.Ask(5, sound = false), decide(PromptEvent.REFRESH, "2026-12-30T08:00", isOpen = true))
    }

    @Test
    fun aPaymentArrivingOutsideThePromptWaitsForTheEvening() {
        assertEquals(PromptAction.Nothing, decide(PromptEvent.REFRESH, "2026-12-29T13:00", waiting = 1))
        assertEquals("even later the same evening", PromptAction.Nothing, decide(PromptEvent.REFRESH, "2026-12-29T22:45", waiting = 1))
    }

    // --- finishing ---

    @Test
    fun theLastPaymentHidesItButOnlyAFinalDecisionClosesIt() {
        assertEquals(PromptAction.Hide, decide(PromptEvent.REFRESH, waiting = 1, offeringUndo = 1, isOpen = true))
        assertEquals("Undo brings it back", PromptAction.Ask(1, sound = false), decide(PromptEvent.REFRESH, waiting = 1, isOpen = true))
        assertEquals(PromptAction.Close, decide(PromptEvent.REFRESH, waiting = 0, isOpen = true))
    }

    // --- nothing captured ---

    @Test
    fun withNothingWaitingItAsksOnceAboutCashUnlessSomethingWasLogged() {
        assertEquals(PromptAction.AskAboutCash, decide(PromptEvent.ALARM, waiting = 0))
        assertEquals(PromptAction.Nothing, decide(PromptEvent.ALARM, waiting = 0, loggedToday = true))
        assertEquals("caught up the next morning", PromptAction.Nothing, decide(PromptEvent.ALARM, "2026-12-30T08:00", waiting = 0))
        assertEquals("swiping it away is enough", PromptAction.Nothing, decide(PromptEvent.SWIPED, waiting = 0))
        assertEquals(PromptAction.Nothing, decide(PromptEvent.REFRESH, waiting = 0))
    }

    // --- the next alarm ---

    private fun next(now: String, isOpen: Boolean = false, minuteOfDay: Int = halfPastNine, zone: ZoneId = india) =
        EveningPrompt.nextAlarm(at(now, zone).toInstant(), minuteOfDay, zone, isOpen).atZone(zone).toLocalDateTime().toString()

    @Test
    fun theNextAlarmIsTonightElseTomorrow() {
        assertEquals("2026-12-29T21:30", next("2026-12-29T18:00"))
        assertEquals("2026-12-30T21:30", next("2026-12-29T22:00"))
        assertEquals("exactly at the time is not an immediate repeat", "2026-12-30T21:30", next("2026-12-29T21:30"))
    }

    @Test
    fun whileOpenItIsEachHourUntilMidnightThenTheNextEvening() {
        assertEquals("2026-12-29T22:30", next("2026-12-29T21:30", isOpen = true))
        assertEquals("a late one doesn't shift the rest", "2026-12-29T23:30", next("2026-12-29T22:41", isOpen = true))
        assertEquals("2026-12-30T21:30", next("2026-12-29T23:31", isOpen = true))
        assertEquals("the next day stays silent until the evening", "2026-12-30T21:30", next("2026-12-30T09:00", isOpen = true))
        assertEquals("no hour left before midnight", "2026-12-30T23:30", next("2026-12-29T23:30", isOpen = true, minuteOfDay = 23 * 60 + 30))
    }

    @Test
    fun daylightSavingMovesTheInstantNotTheTimeOnTheClock() {
        val newYork = ZoneId.of("America/New_York")
        assertEquals("spring forward", "2026-03-08T21:30", next("2026-03-08T00:30", zone = newYork))
        assertEquals("fall back", "2026-11-01T21:30", next("2026-11-01T00:30", zone = newYork))
    }

    // --- what it says ---

    @Test
    fun itNeverShowsAnAmount() {
        assertEquals("1 payment to describe", EveningPrompt.title(1))
        assertEquals("5 payments to describe", EveningPrompt.title(5))
        listOf(EveningPrompt.title(5), EveningPrompt.TEXT, EveningPrompt.CASH_TITLE, EveningPrompt.CASH_TEXT)
            .forEach { assertFalse(it, "₹" in it) }
    }
}
