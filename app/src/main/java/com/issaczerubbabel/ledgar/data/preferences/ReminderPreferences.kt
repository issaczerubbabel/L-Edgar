package com.issaczerubbabel.ledgar.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.reminderDataStore: DataStore<Preferences> by preferencesDataStore(name = "reminder_prefs")

/** 9:30 PM, as minutes since midnight. */
const val DEFAULT_REMINDER_MINUTE_OF_DAY = 21 * 60 + 30

/**
 * Device-local state for the Evening log's prompt, which took over the Daily reminder's settings:
 * whether it's on, what time it asks, whether it is still open, and the last day the user actually
 * logged something. Never synced to the Sheet.
 */
@Singleton
class ReminderPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val REMINDER_ENABLED = booleanPreferencesKey("daily_reminder_enabled")
    private val REMINDER_MINUTE_OF_DAY = intPreferencesKey("daily_reminder_minute_of_day")
    private val PROMPT_OPEN = booleanPreferencesKey("evening_log_open")
    private val ALARM_DUE_AT = longPreferencesKey("evening_log_alarm_due_at")
    private val LAST_LOGGED_EPOCH_DAY = longPreferencesKey("last_logged_epoch_day")

    val reminderEnabled: Flow<Boolean> = context.reminderDataStore.data
        .map { prefs -> prefs[REMINDER_ENABLED] ?: false }

    val reminderMinuteOfDay: Flow<Int> = context.reminderDataStore.data
        .map { prefs -> prefs[REMINDER_MINUTE_OF_DAY] ?: DEFAULT_REMINDER_MINUTE_OF_DAY }

    /** The prompt was shown and payments have waited since, over midnight and restarts too. */
    val promptOpen: Flow<Boolean> = context.reminderDataStore.data
        .map { prefs -> prefs[PROMPT_OPEN] ?: false }

    suspend fun setPromptOpen(open: Boolean) {
        context.reminderDataStore.edit { prefs -> prefs[PROMPT_OPEN] = open }
    }

    /** When the next alarm is due, in epoch millis, so one Android held back or the phone slept through is caught up. */
    val alarmDueAt: Flow<Long?> = context.reminderDataStore.data
        .map { prefs -> prefs[ALARM_DUE_AT] }

    suspend fun setAlarmDueAt(epochMillis: Long) {
        context.reminderDataStore.edit { prefs -> prefs[ALARM_DUE_AT] = epochMillis }
    }

    val lastLoggedEpochDay: Flow<Long?> = context.reminderDataStore.data
        .map { prefs -> prefs[LAST_LOGGED_EPOCH_DAY] }

    suspend fun setReminderEnabled(enabled: Boolean) {
        context.reminderDataStore.edit { prefs ->
            prefs[REMINDER_ENABLED] = enabled
            prefs.remove(ALARM_DUE_AT)
        }
    }

    suspend fun setReminderMinuteOfDay(minuteOfDay: Int) {
        context.reminderDataStore.edit { prefs ->
            prefs[REMINDER_MINUTE_OF_DAY] = minuteOfDay.coerceIn(0, 23 * 60 + 59)
            // The old time's alarm is no longer owed.
            prefs.remove(ALARM_DUE_AT)
        }
    }

    /** Called when Log, Quick log or "Nothing today" happens — never by a Pull or an Import. */
    suspend fun markLoggedToday(epochDay: Long) {
        context.reminderDataStore.edit { prefs -> prefs[LAST_LOGGED_EPOCH_DAY] = epochDay }
    }

    suspend fun hasLoggedToday(epochDay: Long): Boolean = lastLoggedEpochDay.first() == epochDay
}
