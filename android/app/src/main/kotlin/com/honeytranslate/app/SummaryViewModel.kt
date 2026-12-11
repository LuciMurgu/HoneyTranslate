package com.honeytranslate.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.honeytranslate.app.pulse.HealthPulse
import com.honeytranslate.core.ChatTextParser
import com.honeytranslate.core.PulseMath
import com.honeytranslate.core.Reaction
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.HoneyApiException
import com.honeytranslate.core.SummaryReport
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SongSignal
import com.honeytranslate.core.SummaryRequest
import com.honeytranslate.core.TasteProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Welcome : Screen
    data object Home : Screen
    data object Paste : Screen
    data object Settings : Screen
    /** The short music-taste onboarding (also opened again from Settings). */
    data object Taste : Screen
    data class Result(val entryId: String) : Screen
}

sealed interface ReportStatus {
    data object Idle : ReportStatus
    data object Sending : ReportStatus
    data object Sent : ReportStatus
    data class Failed(val message: String) : ReportStatus
}

data class UiState(
    val stack: List<Screen> = listOf(Screen.Home),
    val input: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val consentGiven: Boolean = false,
    val serverUrl: String = "",
    val appKey: String = "",
    val myName: String = "",
    val autoEnabled: Boolean = false,
    val autoPackages: Set<String> = emptySet(),
    val notificationAccess: Boolean = false,
    val history: List<HistoryEntry> = emptyList(),
    val report: ReportStatus = ReportStatus.Idle,
    val taste: TasteProfile = TasteProfile(),
    /** Optional pulse from a watch (Health Connect). On only with access granted. */
    val pulse: PulseState = PulseState(),
) {
    val screen: Screen get() = stack.last()
}

data class PulseState(
    val enabled: Boolean = false,
    val availability: HealthPulse.Availability = HealthPulse.Availability.Unsupported,
    /** Entry id being read right now, to show a quiet "Reading…". */
    val reading: String? = null,
)

class SummaryViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val history = History.get(app)
    private val tasteStore = TasteStore.get(app)
    private val _state = MutableStateFlow(
        UiState(
            stack = when {
                !settings.consentGiven -> listOf(Screen.Welcome)
                // Existing users see the taste questions once too (skippable).
                !tasteStore.profile.value.onboardingSeen -> listOf(Screen.Home, Screen.Taste)
                else -> listOf(Screen.Home)
            },
            taste = tasteStore.profile.value,
            consentGiven = settings.consentGiven,
            serverUrl = settings.serverUrl,
            appKey = settings.appKey,
            myName = settings.myName,
            autoEnabled = settings.autoEnabled,
            autoPackages = settings.autoPackages,
            pulse = PulseState(enabled = settings.pulseEnabled, availability = HealthPulse.availability(app)),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            history.entries.collect { list -> _state.update { it.copy(history = list) } }
        }
        viewModelScope.launch {
            tasteStore.profile.collect { p -> _state.update { it.copy(taste = p) } }
        }
    }

    // --- navigation -------------------------------------------------------------

    fun navigate(screen: Screen) = _state.update { it.copy(stack = it.stack + screen, report = ReportStatus.Idle) }

    /** Returns false when there is nothing to go back to (the activity should close). */
    fun back(): Boolean {
        val s = _state.value
        if (s.stack.size <= 1) return false
        if (s.screen == Screen.Paste) job?.cancel()
        if (s.screen == Screen.Taste) tasteStore.skipOnboarding()
        _state.update { it.copy(stack = it.stack.dropLast(1), loading = false, error = null) }
        return true
    }

    private fun home(): List<Screen> = listOf(if (_state.value.consentGiven) Screen.Home else Screen.Welcome)

    fun onResume(notificationAccess: Boolean) {
        history.refresh()
        _state.update { it.copy(notificationAccess = notificationAccess) }
        refreshPulseAccess()
    }

    // --- consent and input --------------------------------------------------------

    fun giveConsent() {
        settings.consentGiven = true
        val pending = _state.value.input.isNotBlank()
        // Shared text waits for no one: summarize first, ask about music another time.
        val askTaste = !pending && !tasteStore.profile.value.onboardingSeen
        _state.update {
            it.copy(
                consentGiven = true,
                stack = when {
                    pending -> listOf(Screen.Home, Screen.Paste)
                    askTaste -> listOf(Screen.Home, Screen.Taste)
                    else -> listOf(Screen.Home)
                },
            )
        }
        if (pending) summarize()
    }

    fun onInputChange(text: String) = _state.update { it.copy(input = text, error = null) }

    /** Opens the paste screen, optionally pre-filled (for example from the clipboard). */
    fun openPaste(prefill: String? = null) {
        _state.update {
            it.copy(input = prefill ?: it.input, error = null, stack = home() + Screen.Paste)
        }
    }

    /** Text arriving from the share sheet: fill it in and summarize right away. */
    fun onSharedText(text: String) {
        _state.update { it.copy(input = text, error = null) }
        if (_state.value.consentGiven) {
            _state.update { it.copy(stack = listOf(Screen.Home, Screen.Paste)) }
            summarize()
        }
    }

    fun summarize() {
        val s = _state.value
        if (!s.consentGiven) return
        val parsed = ChatTextParser.parse(s.input, s.myName)
        if (parsed.messages.isEmpty()) return
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val result = settings.api().summarize(
                    SummaryRequest(parsed.messages, parsed.senderName, taste = tasteStore.hints())
                )
                val entry = history.add(result, parsed.senderName, parsed.messages.size, automatic = false)
                _state.update {
                    it.copy(loading = false, input = "", stack = listOf(Screen.Home, Screen.Result(entry.id)))
                }
            } catch (e: HoneyApiException) {
                _state.update { it.copy(loading = false, error = e.message ?: "Something went wrong.") }
            }
        }
    }

    // --- results and history ----------------------------------------------------

    /** A summary opened from a "summary ready" notification. */
    fun openEntry(id: String) {
        job?.cancel()
        history.refresh()
        _state.update { it.copy(loading = false, stack = home() + Screen.Result(id), report = ReportStatus.Idle) }
    }

    fun deleteEntry(id: String) {
        history.delete(id)
        _state.update { it.copy(stack = it.stack.filterNot { s -> s == Screen.Result(id) }.ifEmpty { home() }) }
    }

    fun clearHistory() = history.clear()

    fun report(entry: HistoryEntry, reason: String, note: String) {
        val s = _state.value
        _state.update { it.copy(report = ReportStatus.Sending) }
        viewModelScope.launch {
            val status = try {
                settings.api().report(
                    SummaryReport(
                        reason = reason,
                        note = note.take(500),
                        summary = entry.result.summary.take(4000),
                        intensity = entry.result.intensity.coerceIn(0, 10),
                        emotion = entry.result.emotionalState.primary.take(60),
                        model = entry.result.model.take(80),
                    )
                )
                ReportStatus.Sent
            } catch (e: HoneyApiException) {
                ReportStatus.Failed(e.message ?: "Couldn't send the report.")
            }
            _state.update { it.copy(report = status) }
        }
    }

    fun resetReport() = _state.update { it.copy(report = ReportStatus.Idle) }

    // --- music taste ------------------------------------------------------------

    fun finishTaste(era: String?, artists: List<String>, afterGoal: String?) {
        tasteStore.saveAnswers(era, artists, afterGoal)
        closeTaste()
    }

    fun skipTaste() {
        tasteStore.skipOnboarding()
        closeTaste()
    }

    private fun closeTaste() {
        _state.update { s -> s.copy(stack = s.stack.filterNot { it == Screen.Taste }.ifEmpty { home() }) }
    }

    /** Thumbs up/down (tap again to undo), or a play: the on-device learner takes it from here. */
    fun songSignal(slot: String, song: SongPick, signal: SongSignal) = tasteStore.record(slot, song, signal)

    /** A song was opened from this summary: remember when, for the "while listening" pulse. */
    fun songPlayed(entryId: String, slot: String, song: SongPick) {
        songSignal(slot, song, SongSignal.Played)
        history.update(entryId) { if (it.playedAt == null) it.copy(playedAt = System.currentTimeMillis()) else it }
    }

    // --- check-in ---------------------------------------------------------------

    /** "How did this land?" One tap; tapping the same answer again clears it. */
    fun checkIn(entry: HistoryEntry, reaction: Reaction) {
        val old = Reaction.of(entry.checkIn)
        val new = if (old == reaction) null else reaction
        history.update(entry.id) { it.copy(checkIn = new?.key) }
        tasteStore.checkIn(entry.result.intensity.coerceIn(0, 10), old, new)
    }

    fun setAskCheckIn(ask: Boolean) = tasteStore.setAskCheckIn(ask)

    // --- pulse ------------------------------------------------------------------

    /** After the Health Connect permission screen, or when coming back to the app. */
    fun onPulsePermissionResult(granted: Set<String>) {
        val ok = HealthPulse.PERMISSIONS.any { it in granted }
        settings.pulseEnabled = ok
        _state.update { it.copy(pulse = it.pulse.copy(enabled = ok)) }
    }

    fun turnPulseOff() {
        settings.pulseEnabled = false
        history.clearPulse()
        _state.update { it.copy(pulse = it.pulse.copy(enabled = false)) }
        viewModelScope.launch { HealthPulse.revoke(getApplication()) }
    }

    private fun refreshPulseAccess() {
        val app = getApplication<Application>()
        val availability = HealthPulse.availability(app)
        _state.update { it.copy(pulse = it.pulse.copy(availability = availability)) }
        if (!settings.pulseEnabled) return
        viewModelScope.launch {
            // Access can be taken away in Health Connect at any time: follow it.
            if (!HealthPulse.canRead(app)) {
                settings.pulseEnabled = false
                history.clearPulse()
                _state.update { it.copy(pulse = it.pulse.copy(enabled = false)) }
            }
        }
    }

    /**
     * Reads the pulse for one summary while it's on screen. Skips if a recent reading
     * already covers it; [force] is "Check again" (watches sync late).
     */
    fun readPulse(entryId: String, force: Boolean = false) {
        val s = _state.value
        if (!s.pulse.enabled || s.pulse.reading != null) return
        val entry = history.get(entryId) ?: return
        val now = System.currentTimeMillis()
        val p = entry.pulse
        val settled = p != null && p.readAt > entry.createdAt + PulseMath.AFTER_MS &&
            (entry.playedAt == null || p.readAt > entry.playedAt!! + PulseMath.LISTEN_MS)
        if (!force && settled) return
        _state.update { it.copy(pulse = it.pulse.copy(reading = entryId)) }
        viewModelScope.launch {
            val snap = HealthPulse.read(getApplication(), entry, now)
            if (snap != null) history.update(entryId) { it.copy(pulse = snap) }
            _state.update { it.copy(pulse = it.pulse.copy(reading = null)) }
        }
    }

    fun setPersonalize(enabled: Boolean) = tasteStore.setEnabled(enabled)

    fun resetTaste() = tasteStore.reset()

    // --- settings ---------------------------------------------------------------

    fun setAutoEnabled(enabled: Boolean) {
        settings.autoEnabled = enabled
        _state.update { it.copy(autoEnabled = enabled) }
    }

    fun toggleAutoPackage(pkg: String) {
        val next = _state.value.autoPackages.let { if (pkg in it) it - pkg else it + pkg }
        settings.autoPackages = next
        _state.update { it.copy(autoPackages = next) }
    }

    fun saveMyName(name: String) {
        settings.myName = name
        _state.update { it.copy(myName = settings.myName) }
    }

    fun saveServer(serverUrl: String, appKey: String) {
        settings.serverUrl = serverUrl
        settings.appKey = appKey
        _state.update { it.copy(serverUrl = settings.serverUrl, appKey = settings.appKey) }
    }
}
