package com.issaczerubbabel.ledgar.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.issaczerubbabel.ledgar.capture.CaptureIngestor
import com.issaczerubbabel.ledgar.capture.categorize.KeywordDictionary
import com.issaczerubbabel.ledgar.capture.source.BankEmails
import com.issaczerubbabel.ledgar.data.preferences.CapturePreferencesRepository
import com.issaczerubbabel.ledgar.data.preferences.DEFAULT_REMINDER_MINUTE_OF_DAY
import com.issaczerubbabel.ledgar.data.preferences.ReminderPreferences
import com.issaczerubbabel.ledgar.data.preferences.SeenLabel
import com.issaczerubbabel.ledgar.data.repository.CaptureRepository
import com.issaczerubbabel.ledgar.data.repository.DropdownOptionRepository
import com.issaczerubbabel.ledgar.eveninglog.EveningPrompter
import com.issaczerubbabel.ledgar.eveninglog.PromptEvent
import com.issaczerubbabel.ledgar.util.TransactionType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class CaptureSettingsViewModel @Inject constructor(
    private val preferences: CapturePreferencesRepository,
    private val captureRepository: CaptureRepository,
    private val ingestor: CaptureIngestor,
    private val reminderPreferences: ReminderPreferences,
    private val eveningPrompter: EveningPrompter,
    keywords: KeywordDictionary,
    dropdownOptionRepository: DropdownOptionRepository
) : ViewModel() {

    val canonicalKeys: List<String> = keywords.canonicalKeys

    val enabled: StateFlow<Boolean> = preferences.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val eveningLogOn: StateFlow<Boolean> = reminderPreferences.reminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val eveningLogMinuteOfDay: StateFlow<Int> = reminderPreferences.reminderMinuteOfDay
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DEFAULT_REMINDER_MINUTE_OF_DAY)

    /** The same switch as Settings > Evening log. The screen asks for the notification permission first. */
    fun setEveningLog(on: Boolean) {
        viewModelScope.launch {
            reminderPreferences.setReminderEnabled(on)
            eveningPrompter.on(PromptEvent.REFRESH)
        }
    }

    val readBankEmails: StateFlow<Boolean> = preferences.readBankEmails
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** When the latest bank email was read, or null before the first, for the status line ([bankEmailStatus]). */
    val lastBankEmailReadAt: StateFlow<Long?> = preferences.lastBankEmailReadAt
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** The Gmail label the user's filter applies. */
    val bankEmailLabel: StateFlow<String> = preferences.bankEmailLabelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BankEmails.DEFAULT_LABEL)

    /** Another label bank emails arrive under while none are read under the user's, or null ([wrongLabel]). */
    val wrongBankEmailLabel: StateFlow<String?> =
        combine(preferences.otherLabel, preferences.lastBankEmailReadAt, preferences.bankEmailLabelFlow, ::wrongLabel)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val unparsedCount: StateFlow<Int> = captureRepository.observeUnparsedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val categoryMapping: StateFlow<Map<String, String>> = preferences.categoryMappingFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val expenseCategories: StateFlow<List<String>> = dropdownOptionRepository
        .getOptionsByType(TransactionType.EXPENSE_CATEGORY_OPTION)
        .map { options -> options.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Turning capture off also clears queued captures; what was learned stays. */
    fun setEnabled(on: Boolean) {
        viewModelScope.launch {
            preferences.setEnabled(on)
            if (!on) captureRepository.clearPending()
        }
    }

    /** Off ignores Gmail again; what was already captured from email stays. */
    fun setReadBankEmails(on: Boolean) {
        viewModelScope.launch { preferences.setReadBankEmails(on) }
    }

    fun setBankEmailLabel(label: String) {
        viewModelScope.launch { preferences.setBankEmailLabel(label) }
    }

    fun mapCategory(canonical: String, category: String?) {
        viewModelScope.launch {
            preferences.mapCategory(canonical, category)
            ingestor.reguessPending()
        }
    }
}

private val bankEmailTime = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)

/** "Last bank email read: 28 Nov, 3:47 PM", or "None yet, check your Gmail filter" before the first. */
internal fun bankEmailStatus(lastReadAt: Long?, zone: ZoneId): String =
    if (lastReadAt == null) "None yet, check your Gmail filter"
    else "Last bank email read: " + bankEmailTime.format(Instant.ofEpochMilli(lastReadAt).atZone(zone))

/**
 * The label to offer when bank emails keep arriving under one that isn't [label]: [seen], unless an
 * email was read under [label] within a day before it. An email can carry both labels and notify for
 * each, and then nothing is wrong.
 */
internal fun wrongLabel(seen: SeenLabel?, lastReadAt: Long?, label: String): String? = seen
    ?.takeUnless { it.label.equals(label.trim(), ignoreCase = true) }
    ?.takeIf { lastReadAt == null || it.at - lastReadAt > ONE_DAY_MS }
    ?.label

private const val ONE_DAY_MS = 24 * 60 * 60 * 1000L
