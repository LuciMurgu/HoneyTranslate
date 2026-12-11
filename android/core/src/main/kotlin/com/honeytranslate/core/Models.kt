package com.honeytranslate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Mirrors backend/honey_core/schema.py. */
@Serializable
data class ChatMessage(
    val sender: String, // "them" or "me"
    val text: String,
    @SerialName("sent_at") val sentAt: String? = null,
)

@Serializable
data class SummaryRequest(
    val messages: List<ChatMessage>,
    @SerialName("sender_name") val senderName: String? = null,
    @SerialName("output_language") val outputLanguage: String? = null,
)

@Serializable
data class EmotionalState(
    val primary: String,
    val secondary: List<String> = emptyList(),
    val description: String,
)

@Serializable
data class SummaryResult(
    val summary: String,
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val intensity: Int,
    @SerialName("intensity_reason") val intensityReason: String,
    @SerialName("emotional_state") val emotionalState: EmotionalState,
    @SerialName("mentions_safety_concern") val mentionsSafetyConcern: Boolean = false,
    val language: String = "en",
    val disclaimer: String,
    @SerialName("is_ai_generated") val isAiGenerated: Boolean = true,
    @SerialName("advice_filtered") val adviceFiltered: Boolean = false,
    @SerialName("safety_note") val safetyNote: String? = null,
    val model: String = "",
)

/** JSON helpers so the app module doesn't need kotlinx.serialization itself. */
fun SummaryResult.toJson(): String = HoneyApi.json.encodeToString(SummaryResult.serializer(), this)

fun summaryResultFromJson(json: String): SummaryResult? =
    runCatching { HoneyApi.json.decodeFromString(SummaryResult.serializer(), json) }.getOrNull()
