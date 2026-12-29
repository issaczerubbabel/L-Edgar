package com.issaczerubbabel.ledgar.eveninglog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface EveningPrompterEntryPoint {
    fun eveningPrompter(): EveningPrompter
}

private fun BroadcastReceiver.withPrompter(context: Context, block: suspend (EveningPrompter) -> Unit) {
    val prompter = EntryPointAccessors.fromApplication(context.applicationContext, EveningPrompterEntryPoint::class.java).eveningPrompter()
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            block(prompter)
        } finally {
            pending.finish()
        }
    }
}

/**
 * The prompt's alarm, its being swiped away, and its "Nothing today" button. `exported=false`: only
 * this app's own alarm and notification reach it.
 */
class EveningLogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ALARM -> withPrompter(context) { it.on(PromptEvent.ALARM) }
            ACTION_SWIPED -> withPrompter(context) { it.on(PromptEvent.SWIPED) }
            ACTION_NOTHING_TODAY -> withPrompter(context) { it.nothingToday() }
        }
    }

    companion object {
        const val ACTION_ALARM = "com.issaczerubbabel.ledgar.eveninglog.ALARM"
        const val ACTION_SWIPED = "com.issaczerubbabel.ledgar.eveninglog.SWIPED"
        const val ACTION_NOTHING_TODAY = "com.issaczerubbabel.ledgar.eveninglog.NOTHING_TODAY"
    }
}

/**
 * Brings the prompt and its alarm back after a restart or an app update, which clear both, and
 * re-aims the alarm after a clock or time-zone change.
 */
class EveningLogRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = withPrompter(context) { it.on(PromptEvent.REFRESH) }
}
