package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AssistantLanguage(
    val code: String,
    val nativeLabel: String,
    val bcp47Tag: String,
    val wikiSubdomain: String
) {
    AUTO("auto", "Auto-Detect", "en-US", "en"),
    ENGLISH("en", "English", "en-US", "en"),
    URDU("ur", "اردو", "ur-PK", "ur"),
    HINDI("hi", "हिन्दी", "hi-IN", "hi"),
    PUNJABI("pa", "ਪੰਜਾਬੀ", "pa-IN", "pa");

    companion object {
        fun fromCode(raw: String?): AssistantLanguage =
            entries.firstOrNull { it.code == raw } ?: AUTO

        fun detectFromText(text: String): AssistantLanguage {
            if (text.isBlank()) return ENGLISH
            var gurumukhiCount = 0
            var devanagariCount = 0
            var arabicCount = 0
            for (ch in text) {
                when (ch.code) {
                    in 0x0A00..0x0A7F -> gurumukhiCount++
                    in 0x0900..0x097F -> devanagariCount++
                    in 0x0600..0x06FF -> arabicCount++
                }
            }
            return when {
                gurumukhiCount > 0 -> PUNJABI
                devanagariCount > 0 -> HINDI
                arabicCount > 0 -> URDU
                else -> ENGLISH
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val preferredLanguage: String = AssistantLanguage.AUTO.code,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Chat",
    val languageCode: String = AssistantLanguage.AUTO.code,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val text: String = "",
    val language: String? = null,
    val sources: List<String> = emptyList(),
    val actionSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedSources(): List<WebSourceLink> = sources.mapNotNull { encoded ->
        val parts = encoded.split("|", limit = 2)
        if (parts.size == 2 && parts[1].startsWith("http")) {
            WebSourceLink(title = parts[0], url = parts[1])
        } else null
    }
}

data class WebSourceLink(
    val title: String,
    val url: String
)

enum class TaskCategory(val code: String, val label: String) {
    ASSIGNMENT("assignment", "Assignment"),
    ESSAY("essay", "Essay / Report"),
    RESEARCH("research", "Research"),
    AGENT_TASK("agent_task", "Agent Plan"),
    STUDY_NOTES("study_notes", "Study Notes");

    companion object {
        fun fromCode(raw: String?): TaskCategory =
            entries.firstOrNull { it.code == raw } ?: ASSIGNMENT
    }
}

data class TaskStepItem(
    val done: Boolean,
    val text: String
) {
    fun encode(): String = "${if (done) "1" else "0"}|$text"

    companion object {
        fun decode(raw: String): TaskStepItem {
            return when {
                raw.startsWith("1|") -> TaskStepItem(done = true, text = raw.removePrefix("1|"))
                raw.startsWith("0|") -> TaskStepItem(done = false, text = raw.removePrefix("0|"))
                else -> TaskStepItem(done = false, text = raw)
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class AssistantTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = TaskCategory.ASSIGNMENT.code,
    val description: String = "",
    val steps: List<String> = emptyList(),
    val completed: Boolean = false,
    val language: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedSteps(): List<TaskStepItem> = steps.map { TaskStepItem.decode(it) }
}

data class WebSearchItem(
    val title: String,
    val snippet: String,
    val url: String,
    val sourceName: String,
    val imageUrl: String? = null,
    val resourceType: String = "Web"
)

data class WebResearchBundle(
    val query: String,
    val results: List<WebSearchItem>,
    val videoSearchUrl: String,
    val scholarSearchUrl: String,
    val imageSearchUrl: String
)

sealed interface PendingDeviceAction {
    val title: String
    val subtitle: String
    val requiresConfirmation: Boolean

    data class OpenApp(
        override val title: String,
        override val subtitle: String,
        val appName: String,
        val packageName: String,
        val fallbackWebUrl: String? = null,
        override val requiresConfirmation: Boolean = false
    ) : PendingDeviceAction

    data class OpenSettings(
        override val title: String,
        override val subtitle: String,
        val settingsAction: String,
        override val requiresConfirmation: Boolean = false
    ) : PendingDeviceAction

    data class SetAlarm(
        override val title: String,
        override val subtitle: String,
        val hour: Int,
        val minute: Int,
        val label: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class SetTimer(
        override val title: String,
        override val subtitle: String,
        val seconds: Int,
        val label: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class ComposeSms(
        override val title: String,
        override val subtitle: String,
        val phoneNumber: String,
        val recipientName: String,
        val messageBody: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class ComposeWhatsApp(
        override val title: String,
        override val subtitle: String,
        val phoneNumber: String,
        val recipientName: String,
        val messageBody: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class DialCall(
        override val title: String,
        override val subtitle: String,
        val phoneNumber: String,
        val recipientName: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class ComposeSocialPost(
        override val title: String,
        override val subtitle: String,
        val platform: String,
        val packageName: String?,
        val content: String,
        val fallbackUrl: String,
        override val requiresConfirmation: Boolean = true
    ) : PendingDeviceAction

    data class OpenWebUrl(
        override val title: String,
        override val subtitle: String,
        val url: String,
        override val requiresConfirmation: Boolean = false
    ) : PendingDeviceAction
}

data class AgentPlanResult(
    val detectedLanguage: String,
    val needsClarification: Boolean,
    val clarifyingQuestion: String?,
    val needsWebSearch: Boolean,
    val searchQuery: String?,
    val subSteps: List<String>,
    val shouldSaveAsTask: Boolean,
    val taskTitle: String?,
    val taskCategory: String?,
    val actionType: String,
    val targetApp: String?,
    val settingsTarget: String?,
    val recipientName: String?,
    val phoneNumber: String?,
    val messageBody: String?,
    val socialPlatform: String?,
    val alarmHour: Int?,
    val alarmMinute: Int?,
    val alarmLabel: String?,
    val timerSeconds: Int?,
    val url: String?
)

data class AssignmentGenerationResult(
    val title: String,
    val category: String,
    val language: String,
    val content: String,
    val steps: List<String>
)
