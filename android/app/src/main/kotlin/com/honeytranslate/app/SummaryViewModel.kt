package com.honeytranslate.app

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.honeytranslate.app.auto.FailedBursts
import com.honeytranslate.app.auto.People
import com.honeytranslate.app.listen.YouTubeConnect
import com.honeytranslate.app.pulse.HealthPulse
import com.honeytranslate.core.ChatExport
import com.honeytranslate.core.ChatMessage
import com.honeytranslate.core.ChatTextParser
import com.honeytranslate.app.past.ExportReader
import com.honeytranslate.app.past.ScreenshotReader
import com.honeytranslate.core.ScreenshotRequest
import com.honeytranslate.core.PulseMath
import com.honeytranslate.core.Reaction
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.HoneyApiException
import com.honeytranslate.core.PlayResponse
import com.honeytranslate.app.sale.PlaySongPurchases
import com.honeytranslate.app.sale.SongExport
import com.honeytranslate.app.sale.TestSongPurchases
import com.honeytranslate.core.Bought
import com.honeytranslate.core.BuyResult
import com.honeytranslate.core.SongMaking
import com.honeytranslate.core.SongPurchases
import com.honeytranslate.core.SongSale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.honeytranslate.core.SongOptions
import com.honeytranslate.core.SongPick
import com.honeytranslate.core.SummaryReport
import com.honeytranslate.core.SongSignal
import com.honeytranslate.core.SummaryRequest
import com.honeytranslate.core.TasteProfile
import com.honeytranslate.core.YouTubeException
import com.honeytranslate.core.YouTubeLikes
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    /** First run: name, a few music taps, connect WhatsApp, first summary. */
    data object Onboarding : Screen
    data object Home : Screen
    data object Paste : Screen
    data object Settings : Screen
    /** The short music-taste onboarding (also opened again from Settings). */
    data object Taste : Screen
    /** Optional extras, offered once the person has settled in. */
    data object Improve : Screen
    /** "Try it with a past message": how to export a chat, then the long moments found in it. */
    data object Past : Screen
    /**
     * One summary. [focus] is what the person picked on Home before reading:
     * "song" = hear it as made music first, "known" = play the known song first.
     */
    data class Result(val entryId: String, val focus: String? = null) : Screen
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
    /** The paste box holds the reader's own message ("Get the vibe of my message"). */
    val pasteMine: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val consentGiven: Boolean = false,
    /** The AI-processing pop-up is showing (asked just before the first summary). */
    val askConsent: Boolean = false,
    val onboardingDone: Boolean = false,
    val improveInviteDone: Boolean = false,
    /** The message opened in place in the list, if any. */
    val expanded: String? = null,
    /** Extras on (see Settings.extras). */
    val extras: Boolean = false,
    val serverUrl: String = "",
    val appKey: String = "",
    val myName: String = "",
    val autoEnabled: Boolean = false,
    val autoPackages: Set<String> = emptySet(),
    /** Whose messages are read (names or numbers), or everyone in one-to-one chats. */
    val people: Set<String> = emptySet(),
    val everyone: Boolean = false,
    val recentSenders: List<String> = emptyList(),
    val notificationAccess: Boolean = false,
    val history: List<HistoryEntry> = emptyList(),
    /** Automatic summaries that couldn't be made; text in memory only, see [FailedBursts]. */
    val failed: List<FailedBursts.Failed> = emptyList(),
    /** Deleted a moment ago and hidden, until the Undo snackbar goes away. */
    val pendingDelete: String? = null,
    /** A Retry is running for this failed row. */
    val retrying: String? = null,
    val report: ReportStatus = ReportStatus.Idle,
    val taste: TasteProfile = TasteProfile(),
    /** Optional pulse from a watch (Health Connect). On only with access granted. */
    val pulse: PulseState = PulseState(),
    /** "Hear this message as music". */
    val songMaker: SongMakerState = SongMakerState(),
    val sale: SaleState = SaleState(),
    /** "Connect YouTube" progress: reading likes right now, or the last problem. */
    val youtubeBusy: Boolean = false,
    val youtubeError: String? = null,
    /** A WhatsApp export being read, in memory only. */
    val past: PastState = PastState(),
) {
    val screen: Screen get() = stack.last()
}

data class SongMakerState(
    /** null until the server was asked; hidden unless it says available. */
    val options: SongOptions? = null,
    /** Entry id whose song is being made right now. */
    val making: String? = null,
    val error: String? = null,
    val errorFor: String? = null,
    /** Songs with words: null = not asked, true = OK, false = no words. */
    val wordsConsent: Boolean? = null,
    /** "Use words from the message" (personal-use opt-in), and its agreement pop-up. */
    val messageWords: Boolean = false,
    val askMessageWords: Boolean = false,
    /** A song waiting for the one-time "sing it with words?" pop-up. */
    val askWords: PendingSong? = null,
)

/** "Keep this song" downloads. */
data class SaleState(
    /** Localized price, or null when downloads can't be sold (hidden then). */
    val price: String? = null,
    /** Test builds: no charge. */
    val test: Boolean = false,
    /** Entry whose purchase sheet is open. */
    val confirm: String? = null,
    /** Entry being bought or saved right now. */
    val busy: String? = null,
    val message: String? = null,
    val messageFor: String? = null,
)

enum class PastPhase { Howto, Reading, Who, Pick, Group, NotAChat, NoneFound, Shots, ShotsFailed }

/** One long moment found in an exported chat, waiting to be read. Memory only. */
data class Waiting(val other: String, val moment: ChatExport.Moment) {
    val key: String get() = "$other#${moment.id}"
}

/**
 * Exported chats, read on the phone. Several chats can be brought in one after another;
 * each adds its long moments. The moments (message text) live only here, in memory,
 * until they are read, let go, or the app closes. Never saved.
 */
data class PastState(
    val phase: PastPhase = PastPhase.Howto,
    /** The other person in the chat just brought in. */
    val other: String? = null,
    /** Two names to choose from when the export doesn't say who is who. */
    val names: List<String> = emptyList(),
    /** Long moments not read yet, from every chat brought in, newest chat first. */
    val waiting: List<Waiting> = emptyList(),
    /** [Waiting.key] being summarized right now. */
    val busy: String? = null,
    /** More moments being read in the background after the first. */
    val queued: Int = 0,
    val problem: String? = null,
) {
    val people: List<String> get() = waiting.map { it.other }.distinct()
}

data class PendingSong(val entryId: String, val vibe: String?, val style: String)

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
            // First launch is one screen. The music questions are offered later, under
            // the first songs, so nothing stands between a person and their first summary.
            stack = listOf(if (settings.onboardingDone) Screen.Home else Screen.Onboarding),
            onboardingDone = settings.onboardingDone,
            improveInviteDone = settings.improveInviteDone,
            extras = settings.extras,
            taste = tasteStore.profile.value,
            consentGiven = settings.consentGiven,
            serverUrl = settings.serverUrl,
            appKey = settings.appKey,
            myName = settings.myName,
            autoEnabled = settings.autoEnabled,
            autoPackages = settings.autoPackages,
            people = settings.people,
            everyone = settings.everyone,
            recentSenders = settings.recentSenders,
            pulse = PulseState(enabled = settings.pulseEnabled, availability = HealthPulse.availability(app)),
            songMaker = SongMakerState(wordsConsent = settings.songWords, messageWords = settings.messageWords),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            history.entries.collect { list -> _state.update { it.copy(history = list) } }
        }
        viewModelScope.launch {
            FailedBursts.items.collect { list -> _state.update { it.copy(failed = list) } }
        }
        viewModelScope.launch {
            tasteStore.profile.collect { p -> _state.update { it.copy(taste = p) } }
        }
        // Wake a sleeping free-tier server now, so the first summary doesn't wait for it.
        viewModelScope.launch { settings.api().warmUp() }
    }

    // --- navigation -------------------------------------------------------------

    fun navigate(screen: Screen) = _state.update { it.copy(stack = it.stack + screen, report = ReportStatus.Idle) }

    /** Returns false when there is nothing to go back to (the activity should close). */
    fun back(): Boolean {
        val s = _state.value
        if (s.stack.size <= 1) return false
        if (s.screen == Screen.Paste) job?.cancel()
        if (s.screen == Screen.Past && s.past.busy != null) {
            pastJob?.cancel()
            _state.update { it.copy(past = it.past.copy(busy = null, queued = 0)) }
        }
        if (s.screen == Screen.Past && s.past.phase != PastPhase.Pick) {
            // Leaving the how-to, a reading or a problem: keep only what's waiting.
            if (s.past.phase == PastPhase.Reading || s.past.phase == PastPhase.Who || s.past.phase == PastPhase.Shots) pastJob?.cancel()
            pastParsed = null
            _state.update { it.copy(past = it.past.copy(phase = if (it.past.waiting.isEmpty()) PastPhase.Howto else PastPhase.Pick)) }
        }
        if (s.screen == Screen.Taste) tasteStore.skipOnboarding()
        _state.update { it.copy(stack = it.stack.dropLast(1), loading = false, error = null) }
        return true
    }

    private fun home(): List<Screen> = listOf(if (_state.value.onboardingDone) Screen.Home else Screen.Onboarding)

    fun onResume(notificationAccess: Boolean) {
        history.refresh()
        if (_state.value.sale.price != null) viewModelScope.launch { finishUnfinished() }
        _state.update { it.copy(notificationAccess = notificationAccess, recentSenders = settings.recentSenders) }
        refreshSenders()
        refreshPulseAccess()
    }

    /**
     * Notes who is waiting in the notification shade (names only) for the people picker,
     * then shows them. The listener reads the shade on its own thread, so look again shortly.
     */
    fun refreshSenders() {
        com.honeytranslate.app.auto.HoneyNotificationListener.noteWaitingSendersNow()
        viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            _state.update { it.copy(recentSenders = settings.recentSenders) }
        }
    }

    // --- consent and input --------------------------------------------------------

    /** "OK" on the AI-processing pop-up: remember it and carry on with the summary that asked. */
    fun acceptConsent() {
        markConsent()
        _state.update { it.copy(askConsent = false) }
        val next = afterConsent
        afterConsent = null
        if (next != null) next() else summarize()
    }

    fun declineConsent() {
        pendingLabel = null
        afterConsent = null
        _state.update {
            val p = it.past
            val phase = if (p.phase == PastPhase.Shots) (if (p.waiting.isEmpty()) PastPhase.Howto else PastPhase.Pick) else p.phase
            it.copy(askConsent = false, past = p.copy(busy = null, queued = 0, phase = phase))
        }
    }

    /** What to do once the AI-processing pop-up is accepted, when it isn't a pasted summary. */
    private var afterConsent: (() -> Unit)? = null

    private fun markConsent() {
        settings.consentGiven = true
        _state.update { it.copy(consentGiven = true) }
    }

    // --- first run ----------------------------------------------------------------

    fun finishOnboarding() {
        settings.onboardingDone = true
        _state.update { it.copy(onboardingDone = true, stack = listOf(Screen.Home)) }
    }

    /** "Make it yours": opening it or saying no both retire the invitation for good. */
    fun openImprove() {
        answerImproveInvite()
        navigate(Screen.Improve)
    }

    fun answerImproveInvite() {
        settings.improveInviteDone = true
        _state.update { it.copy(improveInviteDone = true) }
    }

    /** Step 2: the few music taps. Typing artists is left for Settings. */
    fun saveFirstRunTaste(era: String?, afterGoal: String?) = tasteStore.saveAnswers(era, emptyList(), afterGoal)

    /**
     * Step 3, after the person agreed to the notification disclosure: watch the picked
     * apps. The disclosure states where messages go, so it also counts as the AI consent.
     */
    fun connectApps(packages: Set<String>) {
        markConsent()
        settings.autoPackages = packages
        settings.autoEnabled = true
        _state.update { it.copy(autoPackages = packages, autoEnabled = true) }
        com.honeytranslate.app.auto.HoneyNotificationListener.catchUpNow()
    }

    /** Step 4: a clearly labelled sample conversation, for when no real one is at hand. */
    fun trySample() {
        finishOnboarding()
        _state.update { it.copy(input = SAMPLE_CONVERSATION, stack = listOf(Screen.Home, Screen.Paste)) }
        summarize(label = "Sample conversation")
    }

    fun onInputChange(text: String) = _state.update { it.copy(input = text, error = null) }

    /** Opens the paste screen, optionally pre-filled (for example from the clipboard). */
    fun openPaste(prefill: String? = null, mine: Boolean = false) {
        _state.update {
            it.copy(input = prefill ?: it.input, pasteMine = mine, error = null, stack = home() + Screen.Paste)
        }
    }

    /** Switches the paste box between someone else's messages and the reader's own. */
    fun setPasteMine(mine: Boolean) = _state.update { it.copy(pasteMine = mine, error = null) }

    /** Text arriving from the share sheet: fill it in and summarize right away. */
    fun onSharedText(text: String) {
        // Sharing is the fastest way in: no first-run steps, only the consent pop-up if needed.
        if (!settings.onboardingDone) finishOnboarding()
        _state.update { it.copy(input = text, pasteMine = false, error = null, stack = listOf(Screen.Home, Screen.Paste)) }
        summarize()
    }

    private var pendingLabel: String? = null

    /** [label] names the result in history when the sender is not a real person (the sample). */
    fun summarize(label: String? = pendingLabel) {
        val s = _state.value
        if (!s.consentGiven) {
            // Ask right now, in a small pop-up; accepting comes back here.
            pendingLabel = label
            _state.update { it.copy(askConsent = true) }
            return
        }
        pendingLabel = null
        if (s.pasteMine) return summarizeMine(s.input)
        val parsed = ChatTextParser.parse(s.input, s.myName)
        if (parsed.messages.isEmpty()) return
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val result = settings.api().summarize(
                    SummaryRequest(parsed.messages, parsed.senderName, taste = tasteStore.hints(), songWords = settings.messageWords)
                )
                val entry = history.add(result, label ?: parsed.senderName, parsed.messages.size, automatic = false)
                _state.update {
                    it.copy(loading = false, input = "", stack = listOf(Screen.Home), expanded = entry.id)
                }
            } catch (e: HoneyApiException) {
                _state.update { it.copy(loading = false, error = e.message ?: "Something went wrong.") }
            }
        }
    }

    /**
     * The reader's own message, read as one piece of text (no speaker lines to split).
     * The server describes how it reads and never suggests changes; the original text
     * is not kept, only the AI reading, like every other summary.
     */
    private fun summarizeMine(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        if (text.length > MAX_OWN_CHARS) {
            _state.update { it.copy(error = "That's too long to read in one go. Try a shorter part of it.") }
            return
        }
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val result = settings.api().summarize(
                    SummaryRequest(
                        listOf(ChatMessage("them", text)),
                        taste = tasteStore.hints(),
                        songWords = settings.messageWords,
                        whose = "mine",
                    )
                )
                val entry = history.add(result, null, 1, automatic = false, mine = true)
                _state.update {
                    it.copy(loading = false, input = "", pasteMine = false, stack = listOf(Screen.Home), expanded = entry.id)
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
        _state.update { it.copy(loading = false, stack = home(), expanded = id, report = ReportStatus.Idle) }
    }

    /** Opens a message in place in the list, or closes it if it is already open. */
    fun toggleExpanded(id: String) =
        _state.update { it.copy(expanded = if (it.expanded == id) null else id, report = ReportStatus.Idle) }

    /** What the songs do right now: calm, feel or lift. Remembered as the default. */
    fun setNeed(goal: String) = tasteStore.setNeed(goal)

    fun setExtras(on: Boolean) {
        settings.extras = on
        _state.update { it.copy(extras = on) }
    }

    fun addPerson(raw: String) {
        val name = raw.trim().take(60)
        if (name.isBlank() || People.matches(name, settings.people)) return
        settings.people = settings.people + name
        settings.recentSenders = settings.recentSenders.filterNot { People.matches(it, setOf(name)) }
        _state.update { it.copy(people = settings.people, recentSenders = settings.recentSenders) }
        com.honeytranslate.app.auto.HoneyNotificationListener.catchUpNow()
    }

    fun removePerson(name: String) {
        settings.people = settings.people - name
        _state.update { it.copy(people = settings.people) }
    }

    fun setEveryone(on: Boolean) {
        settings.everyone = on
        _state.update { it.copy(everyone = on) }
        if (on) com.honeytranslate.app.auto.HoneyNotificationListener.catchUpNow()
    }

    /**
     * Names who sent a message that came in without a name (one shared message carries
     * none). Only the name is kept, with the summary, on this phone.
     */
    fun setSender(id: String, name: String) {
        val clean = name.replace('\n', ' ').trim().take(40)
        if (clean.isBlank()) return
        history.update(id) { it.copy(senderName = clean) }
    }

    /** "See how my reply may come across", under a message: the paste box for the reader's own words. */
    fun openReply() = openPaste("", mine = true)

    /** Hides the message at once; it's really deleted when the Undo snackbar goes away. */
    fun deleteEntry(id: String) {
        commitDelete()
        _state.update { it.copy(pendingDelete = id, expanded = it.expanded.takeIf { e -> e != id }, stack = it.stack.filterNot { s -> s is Screen.Result && s.entryId == id }.ifEmpty { home() }) }
    }

    fun undoDelete() = _state.update { it.copy(pendingDelete = null) }

    fun commitDelete() {
        val id = _state.value.pendingDelete ?: return
        history.delete(id)
        _state.update { it.copy(pendingDelete = null) }
    }

    // --- past messages: WhatsApp exports ----------------------------------------------

    private var pastJob: Job? = null

    /** "Try it with a past message": the how-to, or the moments still waiting. */
    fun openPast() {
        if (!settings.onboardingDone) finishOnboarding()
        _state.update {
            val p = it.past
            val next = if (p.waiting.isNotEmpty()) p.copy(phase = PastPhase.Pick, problem = null) else p.copy(phase = PastPhase.Howto, problem = null)
            it.copy(past = next, stack = home() + Screen.Past)
        }
    }

    /** "Add another chat": back to the how-to, keeping what's waiting. */
    fun addAnotherChat() = _state.update { it.copy(past = it.past.copy(phase = PastPhase.Howto, problem = null)) }

    /** "×" or "Let them go": forget every waiting moment. */
    fun dismissPast() {
        pastJob?.cancel()
        _state.update { it.copy(past = PastState(), stack = if (it.screen == Screen.Past) home() else it.stack) }
    }

    /**
     * An exported chat arrived (shared from WhatsApp, or chosen as a file). It is read on
     * the phone; when the person is clear, the newest long moments are read straight away
     * ([AUTO_READ]) and the others wait as rows to tap. Each chat adds to the list.
     */
    fun onSharedExport(uri: android.net.Uri, subject: String?) {
        if (!settings.onboardingDone) finishOnboarding()
        pastJob?.cancel()
        _state.update {
            it.copy(past = it.past.copy(phase = PastPhase.Reading, busy = null, queued = 0, problem = null), stack = listOf(Screen.Home, Screen.Past))
        }
        pastJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val parsed = withContext(Dispatchers.Default) {
                runCatching {
                    val export = withContext(Dispatchers.IO) { ExportReader.read(app, uri, subject) }
                    export?.let { ChatExport.parse(it.text) to it.name }
                }.getOrNull()
            }
            if (parsed == null || parsed.first.lines.isEmpty()) {
                _state.update { it.copy(past = it.past.copy(phase = PastPhase.NotAChat)) }
                return@launch
            }
            pastParsed = parsed.first
            when (val who = ChatExport.whoIsOther(parsed.first, parsed.second, _state.value.myName)) {
                is ChatExport.Who.Known -> findMoments(who.name)
                is ChatExport.Who.Ask -> _state.update { it.copy(past = it.past.copy(phase = PastPhase.Who, names = who.names)) }
                ChatExport.Who.Group -> { pastParsed = null; _state.update { it.copy(past = it.past.copy(phase = PastPhase.Group)) } }
                ChatExport.Who.Nobody -> { pastParsed = null; _state.update { it.copy(past = it.past.copy(phase = PastPhase.NotAChat)) } }
            }
        }
    }

    // --- screenshots of a chat, from any messenger ----------------------------------------

    /**
     * Screenshots shared to the app or picked. They are shrunk in memory, sent once to be
     * read and summarized, and let go; nothing of them is stored.
     */
    fun onSharedImages(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        if (!settings.onboardingDone) finishOnboarding()
        pastJob?.cancel()
        _state.update { it.copy(past = it.past.copy(phase = PastPhase.Shots, busy = null, problem = null), stack = listOf(Screen.Home, Screen.Past)) }
        if (!_state.value.consentGiven) {
            afterConsent = { readShots(uris) }
            _state.update { it.copy(askConsent = true) }
            return
        }
        readShots(uris)
    }

    private fun readShots(uris: List<android.net.Uri>) {
        pastJob?.cancel()
        _state.update { it.copy(past = it.past.copy(phase = PastPhase.Shots, busy = SHOTS, problem = null)) }
        pastJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val images = withContext(Dispatchers.Default) { runCatching { ScreenshotReader.read(app, uris) }.getOrDefault(emptyList()) }
            if (images.isEmpty()) {
                _state.update { it.copy(past = it.past.copy(phase = PastPhase.ShotsFailed, busy = null, problem = "These images couldn't be opened.")) }
                return@launch
            }
            try {
                val r = settings.api().summarizeScreenshots(
                    ScreenshotRequest(images, taste = tasteStore.hints(), songWords = settings.messageWords)
                )
                val added = history.add(r.result, r.senderName ?: "From screenshots", r.messageCount, automatic = false)
                _state.update { it.copy(past = it.past.copy(phase = if (it.past.waiting.isEmpty()) PastPhase.Howto else PastPhase.Pick, busy = null), stack = listOf(Screen.Home), expanded = added.id) }
            } catch (e: HoneyApiException) {
                _state.update { it.copy(past = it.past.copy(phase = PastPhase.ShotsFailed, busy = null, problem = e.message ?: "Couldn't read these screenshots.")) }
            }
        }
    }

    /** The parsed export, only until its moments are found. */
    private var pastParsed: ChatExport.Parsed? = null

    /** "Whose messages?" answered. */
    fun pickOther(name: String) = findMoments(name)

    private fun findMoments(other: String) {
        val parsed = pastParsed ?: return
        pastParsed = null // the whole chat is let go; only its long moments stay, in memory
        val found = ChatExport.moments(parsed, other).map { Waiting(other, it) }
        if (found.isEmpty()) {
            _state.update { it.copy(past = it.past.copy(phase = PastPhase.NoneFound, other = other)) }
            return
        }
        // A chat brought in again replaces its own earlier moments; other chats stay.
        _state.update {
            it.copy(past = it.past.copy(phase = PastPhase.Pick, other = other, names = emptyList(), waiting = found + it.past.waiting.filterNot { w -> w.other == other }))
        }
        val auto = found.take(AUTO_READ).map { it.key }
        if (!_state.value.consentGiven) {
            afterConsent = { readInOrder(auto) }
            _state.update { it.copy(askConsent = true) }
        } else {
            readInOrder(auto)
        }
    }

    /** Tapped a waiting row: read that one. */
    fun readMoment(key: String) {
        if (_state.value.past.busy != null) return
        if (!_state.value.consentGiven) {
            afterConsent = { readInOrder(listOf(key)) }
            _state.update { it.copy(askConsent = true) }
            return
        }
        readInOrder(listOf(key))
    }

    /**
     * Reads moments one after another. The first opens in the list as soon as it's ready;
     * the rest arrive in the list while the person reads it.
     */
    private fun readInOrder(keys: List<String>) {
        pastJob?.cancel()
        pastJob = viewModelScope.launch {
            var firstAt: Long? = null
            keys.forEachIndexed { i, key ->
                val w = _state.value.past.waiting.firstOrNull { it.key == key } ?: return@forEachIndexed
                _state.update { it.copy(past = it.past.copy(busy = key, queued = keys.size - i - 1, problem = null)) }
                try {
                    val result = settings.api().summarize(
                        SummaryRequest(w.moment.messages, w.other, taste = tasteStore.hints(), songWords = settings.messageWords)
                    )
                    // Read newest first; each older one goes just under it, so the list stays in order.
                    val added = history.add(result, w.other, w.moment.messages.size, automatic = false, createdAt = firstAt?.let { it - i })
                    if (firstAt == null) firstAt = added.createdAt
                    val sent = (w.moment.end ?: w.moment.start)?.atZone(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
                    history.update(added.id) { it.copy(sourceApp = "com.whatsapp", sentAt = sent) }
                    _state.update {
                        val left = it.past.copy(busy = null, waiting = it.past.waiting.filterNot { x -> x.key == key })
                        if (i == 0) it.copy(past = left, stack = listOf(Screen.Home), expanded = added.id) else it.copy(past = left)
                    }
                } catch (e: HoneyApiException) {
                    _state.update {
                        it.copy(past = it.past.copy(busy = null, queued = 0, problem = e.message ?: "Couldn't read it. Try again in a moment."))
                    }
                    return@launch
                }
            }
            _state.update { it.copy(past = it.past.copy(queued = 0)) }
        }
    }

    override fun onCleared() {
        commitDelete()
        super.onCleared()
    }

    /** Retry on a row whose automatic summary couldn't be made. */
    fun retryFailed(id: String) {
        val f = FailedBursts.get(id) ?: return
        if (_state.value.retrying != null) return
        _state.update { it.copy(retrying = id) }
        viewModelScope.launch {
            try {
                val result = settings.api().summarize(SummaryRequest(f.messages, f.senderName, taste = tasteStore.hints()))
                val added = history.add(result, f.senderName, f.messages.size, automatic = true)
                history.update(added.id) { it.copy(sourceApp = f.sourceApp, maybeCut = f.maybeCut) }
                FailedBursts.remove(id)
                _state.update { it.copy(retrying = null, expanded = added.id) }
            } catch (e: HoneyApiException) {
                _state.update { it.copy(retrying = null) }
            }
        }
    }

    fun dismissFailed(id: String) = FailedBursts.remove(id)

    /** "Delete all summaries": also the failed ones waiting for Retry and any moments waiting from an export. */
    fun clearHistory() {
        history.clear()
        FailedBursts.clear()
        pastJob?.cancel()
        _state.update { it.copy(past = PastState()) }
    }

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

    /** Finds a video for the in-app player. Sends the song's title and artist only. */
    suspend fun findVideo(song: SongPick): PlayResponse = settings.api().findVideo(song.title, song.artist)

    /**
     * YouTube's player refused this video; the server stops offering it to anyone.
     * Sends the video id and the player's error code only.
     */
    fun reportRefusedVideo(videoId: String, error: Int) {
        viewModelScope.launch { runCatching { settings.api().reportRefusedVideo(videoId, error) } }
    }

    fun resetReport() = _state.update { it.copy(report = ReportStatus.Idle) }

    // --- music taste ------------------------------------------------------------

    fun finishTaste(era: String?, artists: List<String>, afterGoal: String?) {
        tasteStore.saveAnswers(era, artists, afterGoal)
        closeTaste()
    }

    /** Opens the three music questions (from the invite under a song, or from Settings). */
    fun openTaste() = navigate(Screen.Taste)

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

    // --- a song made from the message ------------------------------------------

    private var songOptionsJob: Job? = null

    private var songOptionsAt = 0L

    /**
     * Asks the server whether it can make songs and which styles it offers (quietly; no
     * answer = hidden). Asked again after 10 minutes, and always when the Style sheet opens
     * ([force]), so new server styles show up without restarting the app.
     */
    fun loadSongOptions(force: Boolean = false) {
        val fresh = System.currentTimeMillis() - songOptionsAt < 10 * 60_000L
        if ((!force && fresh && _state.value.songMaker.options != null) || songOptionsJob?.isActive == true) return
        songOptionsJob = viewModelScope.launch {
            val options = runCatching { settings.api().songOptions() }.getOrNull() ?: return@launch
            songOptionsAt = System.currentTimeMillis()
            _state.update { it.copy(songMaker = it.songMaker.copy(options = options)) }
        }
    }

    /**
     * Tap-to-create only: each track costs money, so nothing is ever made automatically.
     * [words]: an explicit pick from the Change sheet; null = the usual (words when the
     * server can sing and the reader said OK). The first song with words asks first.
     */
    fun makeSong(entry: HistoryEntry, vibe: String?, style: String, words: Boolean? = null) {
        val s = _state.value
        if (s.songMaker.making != null || !SongMaking.allowed(entry.result)) return
        val options = s.songMaker.options
        if (SongMaking.needsWordsConsent(options, settings.songWords, words)) {
            _state.update { it.copy(songMaker = it.songMaker.copy(askWords = PendingSong(entry.id, vibe, style))) }
            return
        }
        start(entry, vibe, style, SongMaking.wantsWords(options, settings.songWords, words))
    }

    /** The answer to "Sing it with words?": OK makes it with words, No words makes an instrumental. */
    fun answerWords(ok: Boolean) {
        val pending = _state.value.songMaker.askWords ?: return
        settings.songWords = ok
        _state.update { it.copy(songMaker = it.songMaker.copy(askWords = null, wordsConsent = ok)) }
        val entry = history.get(pending.entryId) ?: return
        val options = _state.value.songMaker.options
        if (!ok && options?.instrumentalAvailable == false) return
        start(entry, pending.vibe, pending.style, ok)
    }

    fun dismissWords() = _state.update { it.copy(songMaker = it.songMaker.copy(askWords = null)) }

    /** "Use words from the message": turning it on goes through the agreement pop-up. */
    fun setMessageWords(on: Boolean) {
        if (on) {
            _state.update { it.copy(songMaker = it.songMaker.copy(askMessageWords = true)) }
            return
        }
        settings.messageWords = false
        history.clearSongPhrases()
        _state.update { it.copy(songMaker = it.songMaker.copy(messageWords = false, askMessageWords = false)) }
    }

    /** The reader agreed: their choice, personal use, and what is sent where. */
    fun agreeMessageWords(agree: Boolean) {
        if (agree) {
            settings.messageWords = true
            // Using words means singing them: this agreement covers the words pop-up too.
            if (settings.songWords != true) settings.songWords = true
        }
        _state.update {
            it.copy(
                songMaker = it.songMaker.copy(
                    askMessageWords = false,
                    messageWords = settings.messageWords,
                    wordsConsent = settings.songWords,
                )
            )
        }
    }

    /** Settings: turn songs with words on or off again. */
    fun setSongWords(on: Boolean) {
        settings.songWords = on
        _state.update { it.copy(songMaker = it.songMaker.copy(wordsConsent = on)) }
    }

    /** "Change" was closed with Done: remember the sound, so the next song is one tap again. */
    fun setSongSound(style: String, pace: String?, voice: String?) = tasteStore.setSongSound(style, pace, voice)

    private fun start(entry: HistoryEntry, vibe: String?, style: String, words: Boolean) {
        tasteStore.setSongStyle(style)
        val names = listOfNotNull(entry.senderName, _state.value.myName)
        _state.update { it.copy(songMaker = it.songMaker.copy(making = entry.id, error = null, errorFor = null)) }
        viewModelScope.launch {
            val error = try {
                val taste = tasteStore.profile.value
                val options = _state.value.songMaker.options
                val request = SongMaking.request(
                    entry.result, taste, vibe, style, words, names,
                    messageWords = settings.messageWords,
                    pace = taste.songPace?.takeIf { it in SongMaking.paces(options) },
                    voice = taste.songVoice?.takeIf { it in SongMaking.voices(options) },
                )
                val song = settings.api().makeSong(request)
                history.saveSong(entry.id, song)
                null
            } catch (e: HoneyApiException) {
                e.message ?: "Couldn't make the song right now."
            } catch (e: IllegalArgumentException) {
                "The song arrived damaged. Try again later."
            }
            _state.update { it.copy(songMaker = it.songMaker.copy(making = null, error = error, errorFor = error?.let { entry.id })) }
        }
    }

    fun songFile(entry: HistoryEntry) = history.songFile(entry)

    // --- "Keep this song" (download for a price) ----------------------------------

    private val purchases: SongPurchases by lazy {
        if (BuildConfig.PLAY_BILLING) PlaySongPurchases(getApplication()) else TestSongPurchases()
    }
    private var priceJob: Job? = null

    /** Asks Play for the local price once; no price = no download button. */
    fun loadSale() {
        if (_state.value.sale.price != null || priceJob?.isActive == true) return
        priceJob = viewModelScope.launch {
            val price = runCatching { purchases.price() }.getOrNull() ?: return@launch
            _state.update { it.copy(sale = it.sale.copy(price = price, test = purchases.isTest)) }
            finishUnfinished()
        }
    }

    fun askKeep(entry: HistoryEntry) = _state.update { it.copy(sale = it.sale.copy(confirm = entry.id, message = null, messageFor = null)) }

    fun closeKeep() = _state.update { it.copy(sale = it.sale.copy(confirm = null)) }

    /** Buys one download through Play, then saves the song to the Music folder. */
    fun buyKeep(activity: Any, entry: HistoryEntry) {
        if (_state.value.sale.busy != null) return
        _state.update { it.copy(sale = it.sale.copy(busy = entry.id, confirm = null, message = null, messageFor = null)) }
        viewModelScope.launch {
            val message = when (val r = purchases.buy(activity, entry.id)) {
                is BuyResult.Paid -> deliver(r.bought)
                BuyResult.Pending -> "Waiting for your payment to clear. The song is saved as soon as it does."
                BuyResult.Cancelled -> null
                is BuyResult.Failed -> r.message
            }
            _state.update { it.copy(sale = it.sale.copy(busy = null, message = message, messageFor = message?.let { entry.id })) }
        }
    }

    /**
     * Saves the bought song and only then marks the purchase delivered. If saving fails,
     * the purchase stays open: the app retries next time, and Play refunds purchases
     * that are never delivered (acknowledged) within 3 days.
     */
    private suspend fun deliver(bought: Bought): String? {
        val entry = history.get(bought.songId)
        val made = entry?.madeSong
        val file = entry?.let { history.songFile(it) }
        if (entry == null || made == null || file == null) {
            return "This song is no longer on the phone, so it couldn't be saved. You won't be charged."
        }
        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(made.createdAt))
        val uri = withContext(Dispatchers.IO) {
            SongExport.save(getApplication(), file, SongSale.fileName(made, date), made.describe + " (AI-generated)")
        } ?: return "Couldn't save the song. It will try again next time you open the app."
        history.update(entry.id) { e -> e.copy(madeSong = e.madeSong?.copy(savedUri = uri.toString())) }
        purchases.finish(bought)
        return null
    }

    /** Paid purchases that weren't saved yet (app closed, or a delayed payment cleared). */
    private suspend fun finishUnfinished() {
        runCatching { purchases.unfinished() }.getOrDefault(emptyList()).forEach { deliver(it) }
    }

    fun shareSong(entry: HistoryEntry): android.content.Intent? =
        entry.madeSong?.savedUri?.let { SongExport.shareIntent(android.net.Uri.parse(it)) }

    /** "Hear it as music" from Home: one tap makes the song with the usual vibe and style. */
    fun makeSongNow(entry: HistoryEntry) {
        if (entry.madeSong != null || !SongMaking.allowed(entry.result)) return
        viewModelScope.launch {
            val options = _state.value.songMaker.options
                ?: runCatching { settings.api().songOptions() }.getOrNull()?.also { o ->
                    _state.update { it.copy(songMaker = it.songMaker.copy(options = o)) }
                }
            if (options?.available == true) makeSong(entry, null, SongMaking.defaultStyle(tasteStore.profile.value, options, BuildConfig.ROMANIAN_STYLES))
        }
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

    // --- learn from listening (optional) ----------------------------------------

    /**
     * Connect (or refresh) YouTube. If Google needs to ask the listener first,
     * [askUser] gets its consent screen; its answer comes back in [onYouTubeConsent].
     */
    fun connectYouTube(askUser: (PendingIntent) -> Unit) {
        if (_state.value.youtubeBusy) return
        _state.update { it.copy(youtubeBusy = true, youtubeError = null) }
        viewModelScope.launch {
            try {
                when (val step = YouTubeConnect.authorize(getApplication())) {
                    is YouTubeConnect.Step.AskUser -> {
                        _state.update { it.copy(youtubeBusy = false) }
                        askUser(step.intent)
                    }
                    is YouTubeConnect.Step.Token -> importYouTube(step.token)
                }
            } catch (e: Exception) {
                youtubeFailed(e)
            }
        }
    }

    fun onYouTubeConsent(data: Intent?) {
        val token = try {
            YouTubeConnect.fromConsent(getApplication(), data)
        } catch (e: Exception) {
            youtubeFailed(e)
            return
        } ?: return // backed out: nothing changes
        _state.update { it.copy(youtubeBusy = true, youtubeError = null) }
        viewModelScope.launch {
            try {
                importYouTube(token)
            } catch (e: Exception) {
                youtubeFailed(e)
            }
        }
    }

    private suspend fun importYouTube(token: String) {
        val likes = YouTubeLikes()
        val result = try {
            likes.importArtists(token)
        } catch (e: YouTubeException) {
            if (!e.tokenExpired) throw e
            // Google's cached token went stale: drop it and get a fresh one once.
            YouTubeConnect.clearToken(getApplication(), token)
            val again = YouTubeConnect.authorize(getApplication()) as? YouTubeConnect.Step.Token ?: throw e
            likes.importArtists(again.token)
        }
        tasteStore.saveYouTube(result.artists)
        _state.update { it.copy(youtubeBusy = false, youtubeError = null) }
    }

    private fun youtubeFailed(e: Exception) {
        _state.update { it.copy(youtubeBusy = false, youtubeError = e.message ?: "YouTube didn't connect. Try again later.") }
    }

    /** Forgets what came from YouTube and takes back the app's access to the account. */
    fun disconnectYouTube() {
        tasteStore.clearYouTube()
        _state.update { it.copy(youtubeError = null) }
        viewModelScope.launch { YouTubeConnect.revoke(getApplication()) }
    }

    fun setNowPlaying(on: Boolean) = tasteStore.setNowPlaying(on)

    // --- settings ---------------------------------------------------------------

    fun setAutoEnabled(enabled: Boolean) {
        // Turning it on follows the in-app disclosure, which also covers the AI processing.
        if (enabled) markConsent()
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

/** Shown only when the person picks "Try a sample". Clearly fictional. */
/** [PastState.busy] while screenshots are being read. */
internal const val SHOTS = "screenshots"

/** Long moments read straight away from each chat brought in; the rest wait as rows. */
private const val AUTO_READ = 2

private val SAMPLE_CONVERSATION = """
Ana: I can't believe you forgot again
Ana: I told you three times this week that tonight mattered to me
Ana: and you just said ok and went back to your phone
Ana: I'm not even angry anymore, I'm just tired
Ana: it feels like I'm the only one who remembers things about us
""".trimIndent()

/** The server takes up to 20,000 characters per message. */
private const val MAX_OWN_CHARS = 20_000
