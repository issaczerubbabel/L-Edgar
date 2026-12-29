package com.issaczerubbabel.ledgar

import android.app.Application
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.issaczerubbabel.ledgar.data.repository.RecurringRepository
import com.issaczerubbabel.ledgar.sync.SyncScheduler
import com.issaczerubbabel.ledgar.eveninglog.EveningPrompter
import com.issaczerubbabel.ledgar.sync.SyncTriggers
import com.issaczerubbabel.ledgar.util.SystemCurrentDate
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class SheetSyncApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var syncTriggers: SyncTriggers

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var recurringRepository: RecurringRepository

    @Inject
    lateinit var eveningPrompter: EveningPrompter

    @Inject
    lateinit var currentDate: SystemCurrentDate

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        currentDate.start()
        syncTriggers.start()
        syncScheduler.scheduleRecurringMaterialization()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            recurringRepository.materializeDue()
        }
        // Also re-arms its alarm if the setting says on but nothing is scheduled yet, on a fresh
        // install restoring device backup data, for instance.
        eveningPrompter.start()
        // The notification that confirmed a capture without a Description is gone (ADR-0014).
        // Deleting its channel also clears one an older version left showing.
        NotificationManagerCompat.from(this).deleteNotificationChannel(OLD_CAPTURE_CHANNEL_ID)
    }

    private companion object {
        const val OLD_CAPTURE_CHANNEL_ID = "capture_confirmations"
    }
}
