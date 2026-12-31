package com.issaczerubbabel.ledgar.eveninglog

import com.issaczerubbabel.ledgar.data.preferences.ReminderPreferences
import com.issaczerubbabel.ledgar.data.repository.CaptureRepository
import com.issaczerubbabel.ledgar.data.repository.UndoableActions
import com.issaczerubbabel.ledgar.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the Evening log's prompt: gathers what [EveningPrompt] decides from, does what it says, and
 * sets the next alarm. The only place the prompt is shown, taken down, opened or closed.
 */
@Singleton
class EveningPrompter @Inject constructor(
    private val preferences: ReminderPreferences,
    private val captureRepository: CaptureRepository,
    private val undoableActions: UndoableActions,
    private val notifier: EveningLogNotifier,
    private val alarm: EveningLogAlarm,
    @ApplicationScope private val scope: CoroutineScope
) {
    // A swipe, an alarm and a confirmed payment can land together; each must see what the last one did.
    private val mutex = Mutex()

    /** Follows the waiting payments for as long as the app's process lives. The first count also brings the prompt back after a restart. */
    fun start() {
        scope.launch {
            combine(captureRepository.observePending(), undoableActions.hiddenCaptureIds) { pending, hidden ->
                pending.map { it.id }.partition { it in hidden }
            }.distinctUntilChanged().collect { on(PromptEvent.REFRESH) }
        }
    }

    suspend fun on(event: PromptEvent, now: ZonedDateTime = ZonedDateTime.now()) = mutex.withLock {
        if (!preferences.reminderEnabled.first()) return@withLock turnOff()
        val pending = captureRepository.observePending().first()
        val hidden = undoableActions.hiddenCaptureIds.value
        val waiting = EveningLog.count(pending)
        val minuteOfDay = preferences.reminderMinuteOfDay.first()
        val state = PromptState(
            // An alarm still owed (held back by Android, or due while the phone was off) counts as
            // this one, or setting the next alarm below would drop tonight's.
            event = if (preferences.alarmDueAt.first()?.let { it <= now.toInstant().toEpochMilli() } == true) PromptEvent.ALARM else event,
            waiting = waiting,
            offeringUndo = (waiting - EveningLog.count(pending.filterNot { it.id in hidden })).coerceAtLeast(0),
            loggedToday = preferences.hasLoggedToday(now.toLocalDate().toEpochDay()),
            isOpen = preferences.promptOpen.first()
        )
        var isOpen = state.isOpen
        when (val action = EveningPrompt.decide(state, now, minuteOfDay)) {
            is PromptAction.Ask -> {
                notifier.ask(action.count, action.sound)
                isOpen = true
            }
            PromptAction.AskAboutCash -> notifier.askAboutCash()
            PromptAction.Hide -> {
                notifier.cancel()
                isOpen = true
            }
            PromptAction.Close -> {
                notifier.cancel()
                isOpen = false
            }
            PromptAction.Nothing -> Unit
        }
        if (isOpen != state.isOpen) preferences.setPromptOpen(isOpen)
        val next = EveningPrompt.nextAlarm(now.toInstant(), minuteOfDay, now.zone, isOpen)
        alarm.set(next)
        preferences.setAlarmDueAt(next.toEpochMilli())
    }

    /** "Nothing today" on the cash question. */
    suspend fun nothingToday(now: ZonedDateTime = ZonedDateTime.now()) = mutex.withLock {
        preferences.markLoggedToday(now.toLocalDate().toEpochDay())
        notifier.cancel()
    }

    private suspend fun turnOff() {
        notifier.cancel()
        alarm.cancel()
        preferences.setPromptOpen(false)
    }
}
