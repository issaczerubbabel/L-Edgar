package com.issaczerubbabel.ledgar.eveninglog

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.issaczerubbabel.ledgar.EveningLogActivity
import com.issaczerubbabel.ledgar.data.local.SheetSyncDatabase
import com.issaczerubbabel.ledgar.data.local.entity.CapturedTransaction
import com.issaczerubbabel.ledgar.data.preferences.ReminderPreferences
import com.issaczerubbabel.ledgar.data.repository.CaptureRepository
import com.issaczerubbabel.ledgar.data.repository.CaptureRepositoryImpl
import com.issaczerubbabel.ledgar.data.repository.UndoableAction
import com.issaczerubbabel.ledgar.data.repository.UndoableActions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The prompt end to end (#209): the notification Android gets, its alarm, and what is remembered. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class EveningPrompterTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val preferences = ReminderPreferences(context)
    private lateinit var db: SheetSyncDatabase
    private lateinit var undo: UndoableActions
    private lateinit var repo: CaptureRepository
    private lateinit var prompter: EveningPrompter
    private var hash = 0

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, SheetSyncDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        repo = CaptureRepositoryImpl(
            db, db.captureDao(), db.merchantRuleDao(), db.accountAliasDao(), db.expenseDao(), db.unparsedAlertDao(), {}
        )
        undo = UndoableActions(db.expenseDao(), CoroutineScope(Job()))
        prompter = EveningPrompter(preferences, repo, undo, EveningLogNotifier(context), EveningLogAlarm(context), CoroutineScope(Job()))
        // The store is shared by every test in the process.
        preferences.setReminderEnabled(true)
        preferences.setReminderMinuteOfDay(21 * 60 + 30)
        preferences.setPromptOpen(false)
        preferences.markLoggedToday(0)
    }

    @After
    fun tearDown() = db.close()

    private fun at(time: String): ZonedDateTime = LocalDateTime.parse(time).atZone(ZoneId.systemDefault())

    private suspend fun capture(): Long = db.captureDao().insert(
        CapturedTransaction(
            sources = "NOTIF", sender = "HDFC Bank", rawText = "x", rawHash = "h${hash++}", capturedAt = hash.toLong(), txnTime = hash.toLong(),
            amount = 80.0 + hash, direction = "DEBIT", channel = "UPI", merchantRaw = "SWIGGY", merchantNorm = "SWIGGY"
        )
    )

    private fun shown(): Notification? = shadowOf(notifications).getNotification(EveningLogNotifier.TAG, EveningLogNotifier.NOTIFICATION_ID)
    private fun title() = shown()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun nextAlarm() = Instant.ofEpochMilli(shadowOf(alarms).peekNextScheduledAlarm()!!.triggerAtTime).atZone(ZoneId.systemDefault()).toLocalDateTime().toString()

    @Test
    fun inTheEveningItPostsAnOngoingPromptThatOpensTheSheetAndShowsNoAmountOnTheLockScreen() = runBlocking {
        repeat(3) { capture() }

        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))

        val prompt = shown()!!
        assertEquals("3 payments to describe", title())
        assertTrue(prompt.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(0, prompt.flags and Notification.FLAG_AUTO_CANCEL)
        assertNotNull("told when it's swiped away", prompt.deleteIntent)
        assertEquals(EveningLogActivity::class.java.name, shadowOf(prompt.contentIntent).savedIntent.component!!.className)
        assertEquals(Notification.VISIBILITY_PUBLIC, prompt.visibility)
        val everything = prompt.extras.keySet().mapNotNull { prompt.extras.get(it)?.toString() }.joinToString()
        assertFalse(everything, "₹" in everything || "SWIGGY" in everything)
        assertEquals("2026-12-29T22:30", nextAlarm())
    }

    @Test
    fun swipedAwayItIsPostedAgain() = runBlocking {
        capture()
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))
        notifications.cancelAll()

        prompter.on(PromptEvent.SWIPED, at("2026-12-29T21:31"))

        assertEquals("1 payment to describe", title())
    }

    @Test
    fun itGoesWhenTheLastPaymentIsDealtWithAndUndoBringsItBack() = runBlocking {
        val id = capture()
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))

        val action = UndoableAction("Dismissed", hiddenCaptureIds = setOf(id)) {}
        undo.perform(action)
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T21:32"))
        assertNull(shown())
        undo.undo(action)
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T21:33"))
        assertEquals("1 payment to describe", title())

        db.captureDao().markDismissed(id)
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T21:34"))
        assertNull(shown())
        assertFalse(preferences.promptOpen.first())
        assertEquals("nothing more tonight", "2026-12-30T21:30", nextAlarm())

        // One that arrives afterwards waits for the next evening.
        capture()
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T22:00"))
        assertNull(shown())
    }

    @Test
    fun aRestartBringsItBackEvenTheNextDay() = runBlocking {
        capture()
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))
        notifications.cancelAll()

        prompter.on(PromptEvent.REFRESH, at("2026-12-30T08:00"))

        assertEquals("1 payment to describe", title())
        assertEquals("2026-12-30T21:30", nextAlarm())
    }

    @Test
    fun aPaymentArrivingWhileAndroidHoldsTheAlarmBackDoesNotSkipTheEvening() = runBlocking {
        capture()
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T18:00"))
        assertEquals("2026-12-29T21:30", nextAlarm())

        // Due at 21:30, not delivered yet, when another payment lands.
        capture()
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T21:33"))

        assertEquals("2 payments to describe", title())
        // The late alarm itself then changes nothing.
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:38"))
        assertEquals("2026-12-29T22:30", nextAlarm())
    }

    @Test
    fun aPhoneThatWasOffAtTheTimeAsksOnceItIsBackOn() = runBlocking {
        capture()
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T18:00"))

        prompter.on(PromptEvent.REFRESH, at("2026-12-30T07:30"))

        assertEquals("1 payment to describe", title())
    }

    @Test
    fun changingTheTimeOwesNothingForTheOldOne() = runBlocking {
        capture()
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T18:00"))

        preferences.setReminderMinuteOfDay(23 * 60)
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T22:00"))

        assertNull(shown())
        assertEquals("2026-12-29T23:00", nextAlarm())
    }

    @Test
    fun aDayWithNothingAsksAboutCashInANotificationThatCanBeSwipedAway() = runBlocking {
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))

        assertEquals("Nothing logged today", title())
        assertEquals(0, shown()!!.flags and Notification.FLAG_ONGOING_EVENT)
        assertNull(shown()!!.deleteIntent)
        assertEquals(listOf("Add one", "Nothing today"), shown()!!.actions.map { it.title.toString() })

        prompter.nothingToday(at("2026-12-29T21:31"))
        assertNull(shown())
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:40"))
        assertNull(shown())
    }

    @Test
    fun nothingTodayWaitsForAnAlarmStillBeingHandledSoTheQuestionCantComeBack() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val slow = object : CaptureRepository by repo {
            override fun observePending() = flow {
                entered.complete(Unit)
                gate.await()
                emit(emptyList<CapturedTransaction>())
            }
        }
        val prompter = EveningPrompter(preferences, slow, undo, EveningLogNotifier(context), EveningLogAlarm(context), CoroutineScope(Job()))

        val alarm = launch(Dispatchers.IO) { prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30")) }
        entered.await()
        val nothing = launch(Dispatchers.IO) { prompter.nothingToday(at("2026-12-29T21:30")) }
        assertNull("waits its turn", withTimeoutOrNull(500) { nothing.join() })
        gate.complete(Unit)
        joinAll(alarm, nothing)

        assertNull(shown())
        assertTrue(preferences.hasLoggedToday(at("2026-12-29T21:30").toLocalDate().toEpochDay()))
    }

    @Test
    fun turningItOffTakesThePromptAndItsAlarmDown() = runBlocking {
        capture()
        prompter.on(PromptEvent.ALARM, at("2026-12-29T21:30"))

        preferences.setReminderEnabled(false)
        prompter.on(PromptEvent.REFRESH, at("2026-12-29T21:35"))

        assertNull(shown())
        assertNull(shadowOf(alarms).peekNextScheduledAlarm())
        assertFalse(preferences.promptOpen.first())
    }
}
