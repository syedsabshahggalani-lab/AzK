package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.AgentPlanResult
import com.example.data.model.AssignmentGenerationResult
import com.example.data.model.AssistantLanguage
import com.example.data.model.ChatMessage
import com.example.data.model.WebResearchBundle
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AzkAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class AzkAiService {

    private val chatSystemInstruction: Content by lazy {
        content {
            text(
                """
                You are AzK AI, a powerful, honest, futuristic personal AI assistant and agent on Android.
                Core capabilities and rules:
                1. MULTILINGUAL INTELLIGENCE: Fluently understand and respond in Punjabi (ਪੰਜਾਬੀ / Shahmukhi), Urdu (اردو), Hindi (हिन्दी), and English. Automatically match the user's language unless they ask for another language.
                2. CLARITY & EDUCATION: Explain difficult topics simply using clear structure, analogies, and step-by-step reasoning. Support school assignments, essays, applications, reports, and study summaries.
                3. HONEST AGENT REPORTING: Never pretend to have silently sent an SMS/WhatsApp message, placed a call, or changed restricted Android system settings. State clearly when user confirmation or an external app/permission is required.
                4. WEB RESEARCH SYNTHESIS: When live web search sources are provided in context, synthesize and compare information across sources and include source titles/URLs accurately.
                """.trimIndent()
            )
        }
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = chatSystemInstruction
        )

    private val primaryChatModel by lazy {
        createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val agentPlanSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "detectedLanguage" to Schema.enumeration(
                    values = listOf("English", "Urdu", "Hindi", "Punjabi"),
                    description = "Primary language detected in user request"
                ),
                "needsClarification" to Schema.boolean(
                    description = "True if the request is ambiguous and needs a clarifying question before acting"
                ),
                "clarifyingQuestion" to Schema.string(
                    description = "Short clarifying question in the user's language when needsClarification is true",
                    nullable = true
                ),
                "needsWebSearch" to Schema.boolean(
                    description = "True if fresh internet research or factual lookup is helpful"
                ),
                "searchQuery" to Schema.string(
                    description = "Clean search query if needsWebSearch is true",
                    nullable = true
                ),
                "subSteps" to Schema.array(
                    items = Schema.string(),
                    description = "Short breakdown steps (0 to 6 items) for multi-step tasks"
                ),
                "shouldSaveAsTask" to Schema.boolean(
                    description = "True if user wants an assignment, study plan, or multi-step task saved"
                ),
                "taskTitle" to Schema.string(
                    description = "Concise title if shouldSaveAsTask is true",
                    nullable = true
                ),
                "taskCategory" to Schema.enumeration(
                    values = listOf("assignment", "essay", "research", "agent_task", "study_notes"),
                    description = "Category for saved task"
                ),
                "actionType" to Schema.enumeration(
                    values = listOf(
                        "none",
                        "open_app",
                        "open_settings",
                        "set_alarm",
                        "set_timer",
                        "compose_sms",
                        "compose_whatsapp",
                        "dial_call",
                        "compose_social",
                        "open_url"
                    ),
                    description = "Android device or communication action requested by user, or none"
                ),
                "targetApp" to Schema.string(
                    description = "App name such as youtube, chrome, whatsapp, settings, instagram, x, facebook, telegram, linkedin, camera, clock",
                    nullable = true
                ),
                "settingsTarget" to Schema.string(
                    description = "Settings screen such as wifi, bluetooth, display, sound, location, apps, battery, general",
                    nullable = true
                ),
                "recipientName" to Schema.string(
                    description = "Contact or recipient name if messaging or calling",
                    nullable = true
                ),
                "phoneNumber" to Schema.string(
                    description = "Phone number if explicitly provided",
                    nullable = true
                ),
                "messageBody" to Schema.string(
                    description = "Drafted SMS, WhatsApp, or social post content",
                    nullable = true
                ),
                "socialPlatform" to Schema.string(
                    description = "Social media platform such as whatsapp, instagram, x, facebook, telegram, linkedin",
                    nullable = true
                ),
                "alarmHour" to Schema.integer(
                    description = "24-hour value 0..23 for alarm",
                    nullable = true
                ),
                "alarmMinute" to Schema.integer(
                    description = "Minute value 0..59 for alarm",
                    nullable = true
                ),
                "alarmLabel" to Schema.string(
                    description = "Label for alarm or timer",
                    nullable = true
                ),
                "timerSeconds" to Schema.integer(
                    description = "Duration in seconds for timer",
                    nullable = true
                ),
                "url" to Schema.string(
                    description = "Website URL if user asked to open a specific link",
                    nullable = true
                )
            ),
            optionalProperties = listOf(
                "clarifyingQuestion",
                "searchQuery",
                "taskTitle",
                "targetApp",
                "settingsTarget",
                "recipientName",
                "phoneNumber",
                "messageBody",
                "socialPlatform",
                "alarmHour",
                "alarmMinute",
                "alarmLabel",
                "timerSeconds",
                "url"
            )
        )
    }

    private fun agentPlanConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = agentPlanSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryPlannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = agentPlanConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackPlannerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = agentPlanConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val assignmentSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Clear title for the assignment, essay, report, or study guide"),
                "category" to Schema.enumeration(
                    values = listOf("assignment", "essay", "research", "agent_task", "study_notes"),
                    description = "Best matching category"
                ),
                "language" to Schema.string(description = "Language used in the output"),
                "content" to Schema.string(description = "Complete, well-formatted educational response, essay, application, solution, or notes"),
                "steps" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 8 concrete study or execution steps"
                )
            )
        )
    }

    private fun assignmentConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = assignmentSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryAssignmentModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = assignmentConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackAssignmentModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = assignmentConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryChatModel,
        fallback: GenerativeModel = fallbackChatModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun planAgentInstruction(
        userPrompt: String,
        preferredLanguage: AssistantLanguage
    ): AgentPlanResult {
        val langHint = if (preferredLanguage == AssistantLanguage.AUTO) {
            "Auto-detect language (Punjabi, Urdu, Hindi, or English)."
        } else {
            "User prefers ${preferredLanguage.nativeLabel} (${preferredLanguage.code})."
        }

        val planningPrompt = """
            Analyze the user's request for an Android personal AI assistant named AzK AI.
            $langHint
            Determine:
            - Whether internet search is needed (for current facts, research, comparisons, educational lookups, or "search" requests).
            - Whether a device action is requested (open app like YouTube/Chrome/WhatsApp/Settings/Instagram/X/Facebook/Telegram/LinkedIn, set alarm/timer, compose SMS/WhatsApp/social post, or dial call).
            - Whether the request is missing critical info (e.g., wants to set an alarm with no time, or wants to message someone with no topic/recipient) -> set needsClarification=true only if truly impossible to proceed reasonably.
            - Break multi-step instructions into concise subSteps.
            User request: "$userPrompt"
        """.trimIndent()

        val jsonString = runWithFallback(primaryPlannerModel, fallbackPlannerModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(planningPrompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        val stepsArray = json.optJSONArray("subSteps")
        val subSteps = if (stepsArray != null) {
            (0 until stepsArray.length()).mapNotNull { idx ->
                stepsArray.optString(idx).takeIf { it.isNotBlank() }
            }
        } else emptyList()

        return AgentPlanResult(
            detectedLanguage = json.optString("detectedLanguage", "English"),
            needsClarification = json.optBoolean("needsClarification", false),
            clarifyingQuestion = json.optString("clarifyingQuestion").takeIf { it.isNotBlank() && it != "null" },
            needsWebSearch = json.optBoolean("needsWebSearch", false),
            searchQuery = json.optString("searchQuery").takeIf { it.isNotBlank() && it != "null" },
            subSteps = subSteps,
            shouldSaveAsTask = json.optBoolean("shouldSaveAsTask", false),
            taskTitle = json.optString("taskTitle").takeIf { it.isNotBlank() && it != "null" },
            taskCategory = json.optString("taskCategory").takeIf { it.isNotBlank() && it != "null" },
            actionType = json.optString("actionType", "none"),
            targetApp = json.optString("targetApp").takeIf { it.isNotBlank() && it != "null" },
            settingsTarget = json.optString("settingsTarget").takeIf { it.isNotBlank() && it != "null" },
            recipientName = json.optString("recipientName").takeIf { it.isNotBlank() && it != "null" },
            phoneNumber = json.optString("phoneNumber").takeIf { it.isNotBlank() && it != "null" },
            messageBody = json.optString("messageBody").takeIf { it.isNotBlank() && it != "null" },
            socialPlatform = json.optString("socialPlatform").takeIf { it.isNotBlank() && it != "null" },
            alarmHour = if (json.has("alarmHour") && !json.isNull("alarmHour")) json.optInt("alarmHour") else null,
            alarmMinute = if (json.has("alarmMinute") && !json.isNull("alarmMinute")) json.optInt("alarmMinute") else null,
            alarmLabel = json.optString("alarmLabel").takeIf { it.isNotBlank() && it != "null" },
            timerSeconds = if (json.has("timerSeconds") && !json.isNull("timerSeconds")) json.optInt("timerSeconds") else null,
            url = json.optString("url").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    suspend fun streamChatReply(
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        preferredLanguage: AssistantLanguage,
        attachedImage: Bitmap? = null,
        webResearch: WebResearchBundle? = null,
        agentPlan: AgentPlanResult? = null,
        onResetStream: () -> Unit,
        onChunk: (String) -> Unit
    ): String {
        val sdkHistory = historyMessages.takeLast(14).map { msg ->
            content(role = if (msg.role == "model") "model" else "user") {
                text(msg.text)
            }
        }

        val languageDirective = when (preferredLanguage) {
            AssistantLanguage.AUTO -> "Detect the user's language (Punjabi, Urdu, Hindi, or English) and reply naturally in that same language."
            else -> "Respond in ${preferredLanguage.nativeLabel} (${preferredLanguage.name}) unless the user explicitly asks for another language."
        }

        val researchContext = if (webResearch != null && webResearch.results.isNotEmpty()) {
            buildString {
                appendLine("\n[LIVE INTERNET SEARCH RESULTS FOR: \"${webResearch.query}\"]")
                webResearch.results.forEachIndexed { idx, item ->
                    appendLine("${idx + 1}. ${item.title} (${item.sourceName}) - ${item.url}")
                    appendLine("   Summary: ${item.snippet}")
                }
                appendLine("Use these verified sources to answer, compare perspectives, and reference source links clearly.")
            }
        } else ""

        val agentContext = if (agentPlan != null && agentPlan.actionType != "none") {
            "\n[PROPOSED DEVICE ACTION: ${agentPlan.actionType} | Target: ${agentPlan.targetApp ?: agentPlan.socialPlatform ?: agentPlan.settingsTarget ?: "Device"} | Note: Tell the user clearly that an interactive confirmation card is ready below so they can review and confirm before execution.]"
        } else ""

        val fullPromptText = buildString {
            appendLine(languageDirective)
            if (researchContext.isNotBlank()) appendLine(researchContext)
            if (agentContext.isNotBlank()) appendLine(agentContext)
            append("\nUser message:\n")
            append(userPrompt)
        }

        val messageContent = content {
            if (attachedImage != null) {
                image(attachedImage)
            }
            text(fullPromptText)
        }

        return runWithFallback { model ->
            onResetStream()
            val chat = model.startChat(history = sdkHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(messageContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun summarizeSearchResults(
        bundle: WebResearchBundle,
        preferredLanguage: AssistantLanguage,
        onResetStream: () -> Unit,
        onChunk: (String) -> Unit
    ): String {
        val sourcesText = bundle.results.mapIndexed { idx, item ->
            "${idx + 1}. [${item.sourceName}] ${item.title}\nURL: ${item.url}\nSnippet: ${item.snippet}"
        }.joinToString("\n\n")

        val langNote = if (preferredLanguage == AssistantLanguage.AUTO) {
            "Respond in the language of the search query (Punjabi, Urdu, Hindi, or English)."
        } else {
            "Respond in ${preferredLanguage.nativeLabel}."
        }

        val prompt = """
            $langNote
            Research topic: "${bundle.query}"
            Compare and synthesize the following search results into:
            1. Clear Overview
            2. Key Takeaways (bullet points)
            3. Source Comparison (how the sources complement or differ from each other)
            4. Study / Next-Step Suggestions

            Sources:
            $sourcesText
        """.trimIndent()

        return runWithFallback { model ->
            onResetStream()
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun generateAssignmentContent(
        topic: String,
        modeLabel: String,
        preferredLanguage: AssistantLanguage
    ): AssignmentGenerationResult {
        val langNote = if (preferredLanguage == AssistantLanguage.AUTO) {
            "Match the user's input language (Punjabi, Urdu, Hindi, or English)."
        } else {
            "Write the output in ${preferredLanguage.nativeLabel}."
        }

        val prompt = """
            You are AzK AI's Academic & Task Assistant.
            Task mode: $modeLabel
            $langNote
            Topic / Request: "$topic"

            Produce thorough, easy-to-understand material (essay, formal application, report, solved step-by-step explanation, or study notes) and break down 3 to 8 actionable study/completion steps.
        """.trimIndent()

        val jsonString = runWithFallback(primaryAssignmentModel, fallbackAssignmentModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        val stepsJson = json.optJSONArray("steps")
        val steps = if (stepsJson != null) {
            (0 until stepsJson.length()).mapNotNull { idx ->
                stepsJson.optString(idx).takeIf { it.isNotBlank() }
            }
        } else emptyList()

        return AssignmentGenerationResult(
            title = json.optString("title", topic.take(80)),
            category = json.optString("category", "assignment"),
            language = json.optString("language", preferredLanguage.nativeLabel),
            content = json.optString("content", ""),
            steps = steps
        )
    }
}
