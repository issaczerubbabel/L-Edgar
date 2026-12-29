package com.issaczerubbabel.ledgar.eveninglog

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.issaczerubbabel.ledgar.EveningLogActivity
import com.issaczerubbabel.ledgar.QuickLogActivity
import com.issaczerubbabel.ledgar.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Posts the Evening log's prompt. When and what is [EveningPrompt]'s to decide. */
class EveningLogNotifier @Inject constructor(@ApplicationContext private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /**
     * "5 payments to describe", opening the Evening log sheet. Ongoing, and it tells
     * [EveningLogReceiver] when it's swiped away anyway, so that it can be put straight back.
     */
    fun ask(count: Int, sound: Boolean) = post(
        builder(EveningPrompt.title(count), EveningPrompt.TEXT)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(!sound)
            .setNumber(count)
            .setContentIntent(activity(REQUEST_CODE_SHEET, EveningLogActivity.intent(context)))
            .setDeleteIntent(broadcast(REQUEST_CODE_SWIPED, EveningLogReceiver.ACTION_SWIPED))
    )

    /** "Nothing logged today. Paid for anything in cash?": an ordinary notification that can be swiped away. */
    fun askAboutCash() {
        val quickLog = activity(REQUEST_CODE_QUICK_LOG, Intent(context, QuickLogActivity::class.java).setAction(Intent.ACTION_VIEW).addFlags(QUICK_LOG_FLAGS))
        post(
            builder(EveningPrompt.CASH_TITLE, EveningPrompt.CASH_TEXT)
                .setAutoCancel(true)
                .setContentIntent(quickLog)
                .addAction(0, "Add one", quickLog)
                .addAction(0, "Nothing today", broadcast(REQUEST_CODE_NOTHING, EveningLogReceiver.ACTION_NOTHING_TODAY))
        )
    }

    fun cancel() = manager.cancel(TAG, NOTIFICATION_ID)

    /** Public: it has no amount or name, so the lock screen may show it as it is. */
    private fun builder(title: String, text: String) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_qs_log_expense)
        .setContentTitle(title)
        .setContentText(text)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    @SuppressLint("MissingPermission") // areNotificationsEnabled() is checked first.
    private fun post(builder: NotificationCompat.Builder) {
        if (!manager.areNotificationsEnabled()) return
        // The Daily reminder's channel, renamed, so the user's own sound choice for it stays.
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName("Evening log")
                .setDescription("Asks you to describe the day's payments, and stays until you have")
                .build()
        )
        manager.notify(TAG, NOTIFICATION_ID, builder.build())
    }

    private fun activity(requestCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun broadcast(requestCode: Int, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode, Intent(context, EveningLogReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    companion object {
        const val CHANNEL_ID = "daily_reminder"
        const val TAG = "daily_reminder"
        const val NOTIFICATION_ID = 1
        private const val REQUEST_CODE_SHEET = 9101
        private const val REQUEST_CODE_SWIPED = 9102
        private const val REQUEST_CODE_QUICK_LOG = 9103
        private const val REQUEST_CODE_NOTHING = 9104

        /** As the Quick Settings tile and the app shortcut open it. */
        private const val QUICK_LOG_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY
    }
}
