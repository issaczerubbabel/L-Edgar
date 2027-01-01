package com.issaczerubbabel.ledgar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.issaczerubbabel.ledgar.data.preferences.ThemePreferenceRepository
import com.issaczerubbabel.ledgar.ui.screens.EveningLogSheet
import com.issaczerubbabel.ledgar.ui.theme.SheetSyncTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The Evening log over whatever is on screen, like Quick log: outside App Lock, but never shown
 * over the lock screen, so the phone has to be unlocked first. Only this app's own notification
 * opens it.
 */
@AndroidEntryPoint
class EveningLogActivity : ComponentActivity() {

    @Inject
    lateinit var themeRepository: ThemePreferenceRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val isDark by themeRepository.isDarkTheme.collectAsStateWithLifecycle(initialValue = true)
            SheetSyncTheme(isDarkTheme = isDark) {
                Surface(color = Color.Transparent) {
                    EveningLogSheet(onClose = ::finishAndRemoveTask, onOpenToReview = ::openToReview, onAddMissing = ::openQuickLog)
                }
            }
        }
    }

    /** The app itself, so App Lock applies before To review shows. */
    private fun openToReview() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_CAPTURE_INBOX, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finishAndRemoveTask()
    }

    private fun openQuickLog() {
        startActivity(Intent(this, QuickLogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finishAndRemoveTask()
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, EveningLogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
