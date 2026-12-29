package com.issaczerubbabel.ledgar.eveninglog

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject

/**
 * The Evening log's one alarm. Kept apart from [com.issaczerubbabel.ledgar.sync.SyncScheduler],
 * which stays the only place *sync* work is queued: this only ever leads to a local notification.
 *
 * Inexact ([AlarmManager.setWindow]): the prompt has no need for the exact-alarm permission, denied
 * by default on Android 14 and later, and a periodic WorkManager job can drift by hours.
 */
class EveningLogAlarm @Inject constructor(@ApplicationContext private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /** Replaces any alarm already set. */
    fun set(at: Instant) =
        alarmManager.setWindow(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), WINDOW_LENGTH_MILLIS, pendingIntent())

    fun cancel() = alarmManager.cancel(pendingIntent())

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE, Intent(context, EveningLogReceiver::class.java).setAction(EveningLogReceiver.ACTION_ALARM),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private companion object {
        const val REQUEST_CODE = 9001
        /** The shortest window Android 12 and later honour. */
        const val WINDOW_LENGTH_MILLIS = 10 * 60 * 1000L
    }
}
