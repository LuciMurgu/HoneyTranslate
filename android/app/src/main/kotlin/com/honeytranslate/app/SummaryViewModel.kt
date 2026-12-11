package com.honeytranslate.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.honeytranslate.core.ChatTextParser
import com.honeytranslate.core.HoneyApi
import com.honeytranslate.core.HoneyApiException
import com.honeytranslate.core.SummaryRequest
import com.honeytranslate.core.SummaryResult
import com.honeytranslate.app.auto.SummaryNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SummaryStatus {
    data object Idle : SummaryStatus
    data object Loading : SummaryStatus
    data class Done(val result: SummaryResult) : SummaryStatus
    data class Failed(val message: String) : SummaryStatus
}

data class UiState(
    val input: String = "",
    val status: SummaryStatus = SummaryStatus.Idle,
    val consentGiven: Boolean = false,
    val showSettings: Boolean = false,
    val serverUrl: String = "",
    val appKey: String = "",
    val myName: String = "",
    val autoEnabled: Boolean = false,
    val autoPackages: Set<String> = emptySet(),
    val notificationAccess: Boolean = false,
)

class SummaryViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val _state = MutableStateFlow(
        UiState(
            consentGiven = settings.consentGiven,
            serverUrl = settings.serverUrl,
            appKey = settings.appKey,
            myName = settings.myName,
            autoEnabled = settings.autoEnabled,
            autoPackages = settings.autoPackages,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    fun onInputChange(text: String) = _state.update { it.copy(input = text, status = SummaryStatus.Idle) }

    /** Text arriving from the share sheet: fill it in and summarize right away. */
    fun onSharedText(text: String) {
        onInputChange(text)
        if (_state.value.consentGiven) summarize()
    }

    fun giveConsent() {
        settings.consentGiven = true
        _state.update { it.copy(consentGiven = true) }
        if (_state.value.input.isNotBlank()) summarize()
    }

    fun summarize() {
        val s = _state.value
        val parsed = ChatTextParser.parse(s.input, s.myName)
        if (parsed.messages.isEmpty()) return
        job?.cancel()
        _state.update { it.copy(status = SummaryStatus.Loading) }
        job = viewModelScope.launch {
            val api = HoneyApi(s.serverUrl, s.appKey)
            val status = try {
                SummaryStatus.Done(api.summarize(SummaryRequest(parsed.messages, parsed.senderName)))
            } catch (e: HoneyApiException) {
                SummaryStatus.Failed(e.message ?: "Something went wrong.")
            }
            _state.update { it.copy(status = status) }
        }
    }

    fun clear() {
        job?.cancel()
        _state.update { it.copy(input = "", status = SummaryStatus.Idle) }
    }

    /** A result opened from a "summary ready" notification. */
    fun showStoredResult(token: String) {
        job?.cancel()
        val status = SummaryNotifier.results.get(token)?.let { SummaryStatus.Done(it) }
            ?: SummaryStatus.Failed("This summary is no longer available. Summaries are kept in memory only.")
        _state.update { it.copy(input = "", status = status) }
    }

    fun setAutoEnabled(enabled: Boolean) {
        settings.autoEnabled = enabled
        if (!enabled) SummaryNotifier.results.clear()
        _state.update { it.copy(autoEnabled = enabled) }
    }

    fun toggleAutoPackage(pkg: String) {
        val next = _state.value.autoPackages.let { if (pkg in it) it - pkg else it + pkg }
        settings.autoPackages = next
        _state.update { it.copy(autoPackages = next) }
    }

    fun refreshNotificationAccess(granted: Boolean) = _state.update { it.copy(notificationAccess = granted) }

    fun openSettings(open: Boolean) = _state.update { it.copy(showSettings = open) }

    fun saveSettings(serverUrl: String, appKey: String, myName: String) {
        settings.serverUrl = serverUrl
        settings.appKey = appKey
        settings.myName = myName
        _state.update {
            it.copy(serverUrl = settings.serverUrl, appKey = settings.appKey, myName = settings.myName, showSettings = false)
        }
    }
}
