package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AzkAiService
import com.example.data.model.AssignmentGenerationResult
import com.example.data.model.AssistantLanguage
import com.example.data.model.AssistantTask
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.PendingDeviceAction
import com.example.data.model.TaskCategory
import com.example.data.model.TaskStepItem
import com.example.data.model.WebResearchBundle
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.preferences.UserSettings
import com.example.data.remote.WebSearchService
import com.example.data.repository.FirestoreRepository
import com.example.platform.ContactEntry
import com.example.platform.DeviceActionExecutor
import com.example.ui.theme.ThemePreference
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "AzkViewModel"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface ChatTurnState {
    data object Idle : ChatTurnState
    data object Planning : ChatTurnState
    data object Searching : ChatTurnState
    data class Streaming(val text: String) : ChatTurnState
    data class Error(val message: String) : ChatTurnState
}

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Loaded(
        val bundle: WebResearchBundle,
        val summaryText: String = "",
        val isSummarizing: Boolean = false,
        val summaryError: String? = null
    ) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

sealed interface StudyUiState {
    data object Idle : StudyUiState
    data object Generating : StudyUiState
    data class Generated(val result: AssignmentGenerationResult) : StudyUiState
    data class Error(val message: String) : StudyUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AzkViewModel(
    private val currentUserId: String,
    private val userDisplayName: String,
    private val userEmail: String?,
    private val firestoreRepo: FirestoreRepository,
    private val aiService: AzkAiService,
    private val webSearchService: WebSearchService,
    private val prefsRepo: UserPreferencesRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings> = prefsRepo.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UserSettings()
        )

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        firestoreRepo.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { list ->
                if (_selectedConversationId.value == null && list.isNotEmpty()) {
                    _selectedConversationId.value = list.first().id
                }
                UiState.Success(list)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing conversations", root)
                emit(UiState.Error(root.message ?: "Failed to load conversation history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _selectedConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                firestoreRepo.observeMessages(currentUserId, convId)
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val root = firestoreError ?: error
                        Log.w(TAG, "Error observing messages", root)
                        emit(UiState.Error(root.message ?: "Failed to load messages"))
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Success(emptyList())
        )

    val tasksState: StateFlow<UiState<List<AssistantTask>>> =
        firestoreRepo.observeTasks(currentUserId)
            .map<List<AssistantTask>, UiState<List<AssistantTask>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing tasks", root)
                emit(UiState.Error(root.message ?: "Failed to load tasks"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _chatTurnState = MutableStateFlow<ChatTurnState>(ChatTurnState.Idle)
    val chatTurnState: StateFlow<ChatTurnState> = _chatTurnState.asStateFlow()

    private val _pendingAction = MutableStateFlow<PendingDeviceAction?>(null)
    val pendingAction: StateFlow<PendingDeviceAction?> = _pendingAction.asStateFlow()

    private val _agentStepsPreview = MutableStateFlow<List<String>>(emptyList())
    val agentStepsPreview: StateFlow<List<String>> = _agentStepsPreview.asStateFlow()

    private val _searchState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _studyState = MutableStateFlow<StudyUiState>(StudyUiState.Idle)
    val studyState: StateFlow<StudyUiState> = _studyState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastSpokenReply = MutableStateFlow<Pair<String, AssistantLanguage>?>(null)
    val lastSpokenReply: StateFlow<Pair<String, AssistantLanguage>?> = _lastSpokenReply.asStateFlow()

    init {
        viewModelScope.launch {
            firestoreRepo.ensureUserProfile(
                userId = currentUserId,
                displayName = userDisplayName,
                email = userEmail,
                preferredLanguage = settings.value.preferredLanguage
            )
        }
    }

    fun selectConversation(conversationId: String) {
        _selectedConversationId.value = conversationId
        _chatTurnState.value = ChatTurnState.Idle
        _pendingAction.value = null
        _agentStepsPreview.value = emptyList()
    }

    fun startNewConversation() {
        _selectedConversationId.value = null
        _chatTurnState.value = ChatTurnState.Idle
        _pendingAction.value = null
        _agentStepsPreview.value = emptyList()
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.deleteConversation(currentUserId, conversationId)
            if (res.isSuccess && _selectedConversationId.value == conversationId) {
                _selectedConversationId.value = null
            } else if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete conversation"
            }
        }
    }

    fun sendMessage(
        userPrompt: String,
        attachedImage: Bitmap? = null,
        forceWebSearch: Boolean = false,
        lookupContacts: (String) -> List<ContactEntry> = { emptyList() }
    ) {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isBlank() && attachedImage == null) return

        viewModelScope.launch {
            _pendingAction.value = null
            _agentStepsPreview.value = emptyList()
            _chatTurnState.value = ChatTurnState.Planning

            val preferredLang = settings.value.preferredLanguage
            val existingMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()

            try {
                // Ensure a Firestore conversation exists
                var convId = _selectedConversationId.value
                val isFirstTurn = convId.isNullOrBlank()
                if (convId.isNullOrBlank()) {
                    val created = firestoreRepo.createConversation(
                        userId = currentUserId,
                        title = cleanPrompt.take(55).ifBlank { "Image Analysis" },
                        languageCode = preferredLang.code
                    )
                    convId = created.getOrElse { err ->
                        _chatTurnState.value = ChatTurnState.Error(err.localizedMessage ?: "Could not create chat")
                        return@launch
                    }
                    _selectedConversationId.value = convId
                }

                // Save user message immediately
                val userMsgResult = firestoreRepo.addMessage(
                    userId = currentUserId,
                    conversationId = convId,
                    role = "user",
                    text = if (attachedImage != null && cleanPrompt.isBlank()) "Analyze this image." else cleanPrompt,
                    language = null,
                    updatedTitle = if (isFirstTurn) cleanPrompt.take(55).ifBlank { "Visual Q&A" } else null
                )
                if (userMsgResult.isFailure) {
                    _chatTurnState.value = ChatTurnState.Error(
                        userMsgResult.exceptionOrNull()?.localizedMessage ?: "Failed to save message"
                    )
                    return@launch
                }

                // Step 1: Agent Planner (Structured JSON)
                val plan = if (cleanPrompt.isNotBlank()) {
                    runCatching { aiService.planAgentInstruction(cleanPrompt, preferredLang) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                } else null

                if (plan != null) {
                    _agentStepsPreview.value = plan.subSteps
                }

                // If instruction is genuinely ambiguous, ask the clarifying question directly
                if (plan != null && plan.needsClarification && !plan.clarifyingQuestion.isNullOrBlank()) {
                    val question = plan.clarifyingQuestion
                    firestoreRepo.addMessage(
                        userId = currentUserId,
                        conversationId = convId,
                        role = "model",
                        text = question,
                        language = plan.detectedLanguage,
                        actionSummary = "Clarification requested"
                    )
                    _chatTurnState.value = ChatTurnState.Idle
                    if (settings.value.voiceOutputEnabled) {
                        _lastSpokenReply.value = question to preferredLang
                    }
                    return@launch
                }

                // Step 2: Live Web Search if requested or planned
                val shouldSearch = forceWebSearch || (plan?.needsWebSearch == true && !plan.searchQuery.isNullOrBlank())
                val researchBundle = if (shouldSearch) {
                    _chatTurnState.value = ChatTurnState.Searching
                    val query = plan?.searchQuery?.takeIf { !forceWebSearch } ?: cleanPrompt
                    webSearchService.searchInternet(query, preferredLang)
                } else null

                // Step 3: Resolve any contact number if messaging/calling and READ_CONTACTS was granted
                val resolvedPlan = if (plan != null && !plan.recipientName.isNullOrBlank() && plan.phoneNumber.isNullOrBlank()) {
                    val matches = lookupContacts(plan.recipientName)
                    if (matches.isNotEmpty()) {
                        plan.copy(phoneNumber = matches.first().phoneNumber)
                    } else plan
                } else plan

                // Step 4: Stream Gemini response
                val replyText = aiService.streamChatReply(
                    historyMessages = existingMessages,
                    userPrompt = cleanPrompt.ifBlank { "Please analyze the attached image clearly." },
                    preferredLanguage = preferredLang,
                    attachedImage = attachedImage,
                    webResearch = researchBundle,
                    agentPlan = resolvedPlan,
                    onResetStream = { _chatTurnState.value = ChatTurnState.Streaming("") },
                    onChunk = { accumulated -> _chatTurnState.value = ChatTurnState.Streaming(accumulated) }
                )

                if (replyText.isBlank()) {
                    _chatTurnState.value = ChatTurnState.Error("AzK AI returned an empty response. Please retry.")
                    return@launch
                }

                // Prepare proposed device action card (strictly confirmation-gated for calls/messages/alarms)
                val deviceAction = resolvedPlan?.let { DeviceActionExecutor.toPendingAction(it) }
                _pendingAction.value = deviceAction

                // Auto-save multi-step agent task or study plan if requested
                if (resolvedPlan?.shouldSaveAsTask == true && !resolvedPlan.taskTitle.isNullOrBlank()) {
                    val category = TaskCategory.fromCode(resolvedPlan.taskCategory)
                    val steps = resolvedPlan.subSteps.map { TaskStepItem(done = false, text = it) }
                    firestoreRepo.createTask(
                        userId = currentUserId,
                        title = resolvedPlan.taskTitle,
                        category = category,
                        description = replyText.take(4000),
                        steps = steps,
                        language = resolvedPlan.detectedLanguage
                    )
                }

                val encodedSources = researchBundle?.results?.take(6)?.map { "${it.title}|${it.url}" }.orEmpty()
                val actionSummary = deviceAction?.title

                firestoreRepo.addMessage(
                    userId = currentUserId,
                    conversationId = convId,
                    role = "model",
                    text = replyText,
                    language = resolvedPlan?.detectedLanguage,
                    sources = encodedSources,
                    actionSummary = actionSummary
                )

                _chatTurnState.value = ChatTurnState.Idle
                if (settings.value.voiceOutputEnabled) {
                    val spokenLang = when (resolvedPlan?.detectedLanguage?.lowercase()) {
                        "urdu" -> AssistantLanguage.URDU
                        "hindi" -> AssistantLanguage.HINDI
                        "punjabi" -> AssistantLanguage.PUNJABI
                        "english" -> AssistantLanguage.ENGLISH
                        else -> preferredLang
                    }
                    _lastSpokenReply.value = replyText to spokenLang
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _chatTurnState.value = ChatTurnState.Error("Request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to process AI chat turn", e)
                _chatTurnState.value = ChatTurnState.Error(e.localizedMessage ?: "AI request failed.")
            }
        }
    }

    fun updatePendingActionDetails(recipientName: String? = null, phoneNumber: String? = null, messageBody: String? = null) {
        val current = _pendingAction.value ?: return
        _pendingAction.value = when (current) {
            is PendingDeviceAction.ComposeSms -> current.copy(
                recipientName = recipientName ?: current.recipientName,
                phoneNumber = phoneNumber ?: current.phoneNumber,
                messageBody = messageBody ?: current.messageBody
            )
            is PendingDeviceAction.ComposeWhatsApp -> current.copy(
                recipientName = recipientName ?: current.recipientName,
                phoneNumber = phoneNumber ?: current.phoneNumber,
                messageBody = messageBody ?: current.messageBody
            )
            is PendingDeviceAction.DialCall -> current.copy(
                recipientName = recipientName ?: current.recipientName,
                phoneNumber = phoneNumber ?: current.phoneNumber
            )
            is PendingDeviceAction.ComposeSocialPost -> current.copy(
                content = messageBody ?: current.content
            )
            else -> current
        }
    }

    fun queueDeviceAction(action: PendingDeviceAction) {
        _pendingAction.value = action
    }

    fun dismissPendingAction() {
        _pendingAction.value = null
    }

    fun reportActionOutcome(message: String) {
        _statusBanner.value = message
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun consumeSpokenReply() {
        _lastSpokenReply.value = null
    }

    // --- Internet Search & Research ---

    fun runInternetSearch(query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            _searchState.value = SearchUiState.Loading
            try {
                val bundle = webSearchService.searchInternet(clean, settings.value.preferredLanguage)
                _searchState.value = SearchUiState.Loaded(bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Search failed", e)
                _searchState.value = SearchUiState.Error(e.localizedMessage ?: "Search failed")
            }
        }
    }

    fun summarizeAndCompareSearch() {
        val current = _searchState.value as? SearchUiState.Loaded ?: return
        if (current.bundle.results.isEmpty()) {
            _searchState.value = current.copy(summaryError = "No web snippets available to summarize.")
            return
        }
        viewModelScope.launch {
            _searchState.value = current.copy(isSummarizing = true, summaryError = null, summaryText = "")
            try {
                val full = aiService.summarizeSearchResults(
                    bundle = current.bundle,
                    preferredLanguage = settings.value.preferredLanguage,
                    onResetStream = {
                        val latest = _searchState.value as? SearchUiState.Loaded ?: return@summarizeSearchResults
                        _searchState.value = latest.copy(summaryText = "", isSummarizing = true)
                    },
                    onChunk = { accumulated ->
                        val latest = _searchState.value as? SearchUiState.Loaded ?: return@summarizeSearchResults
                        _searchState.value = latest.copy(summaryText = accumulated, isSummarizing = true)
                    }
                )
                val latest = _searchState.value as? SearchUiState.Loaded
                if (latest != null) {
                    _searchState.value = latest.copy(summaryText = full, isSummarizing = false)
                }
            } catch (e: TimeoutCancellationException) {
                val latest = _searchState.value as? SearchUiState.Loaded
                if (latest != null) {
                    _searchState.value = latest.copy(isSummarizing = false, summaryError = "Summary timed out.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val latest = _searchState.value as? SearchUiState.Loaded
                if (latest != null) {
                    _searchState.value = latest.copy(
                        isSummarizing = false,
                        summaryError = e.localizedMessage ?: "Failed to summarize search results."
                    )
                }
            }
        }
    }

    fun saveSearchAsTask() {
        val current = _searchState.value as? SearchUiState.Loaded ?: return
        viewModelScope.launch {
            val description = buildString {
                if (current.summaryText.isNotBlank()) {
                    appendLine(current.summaryText)
                    appendLine()
                }
                appendLine("Sources:")
                current.bundle.results.forEach { appendLine("- ${it.title}: ${it.url}") }
            }
            val steps = listOf(
                TaskStepItem(false, "Review primary source summaries"),
                TaskStepItem(false, "Explore related videos or academic links"),
                TaskStepItem(false, "Write final study notes")
            )
            val res = firestoreRepo.createTask(
                userId = currentUserId,
                title = "Research: ${current.bundle.query}".take(150),
                category = TaskCategory.RESEARCH,
                description = description,
                steps = steps
            )
            _statusBanner.value = if (res.isSuccess) "Saved research to Tasks." else "Could not save task."
        }
    }

    // --- Assignment & Study Studio ---

    fun generateAssignment(topic: String, modeLabel: String) {
        val clean = topic.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            _studyState.value = StudyUiState.Generating
            try {
                val result = aiService.generateAssignmentContent(
                    topic = clean,
                    modeLabel = modeLabel,
                    preferredLanguage = settings.value.preferredLanguage
                )
                _studyState.value = StudyUiState.Generated(result)
            } catch (e: TimeoutCancellationException) {
                _studyState.value = StudyUiState.Error("Generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Study generation failed", e)
                _studyState.value = StudyUiState.Error(e.localizedMessage ?: "Failed to generate study material.")
            }
        }
    }

    fun saveGeneratedAssignmentToTasks() {
        val current = _studyState.value as? StudyUiState.Generated ?: return
        viewModelScope.launch {
            val res = firestoreRepo.createTask(
                userId = currentUserId,
                title = current.result.title,
                category = TaskCategory.fromCode(current.result.category),
                description = current.result.content,
                steps = current.result.steps.map { TaskStepItem(false, it) },
                language = current.result.language
            )
            _statusBanner.value = if (res.isSuccess) "Saved to Tasks & Study Plans." else "Failed to save task."
        }
    }

    fun createManualTask(title: String, category: TaskCategory, description: String, rawSteps: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val steps = rawSteps.lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .map { TaskStepItem(false, it) }
            val res = firestoreRepo.createTask(
                userId = currentUserId,
                title = title,
                category = category,
                description = description,
                steps = steps
            )
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to create task."
            }
        }
    }

    fun toggleTaskStep(task: AssistantTask, stepIndex: Int) {
        val parsed = task.parsedSteps().toMutableList()
        if (stepIndex !in parsed.indices) return
        parsed[stepIndex] = parsed[stepIndex].copy(done = !parsed[stepIndex].done)
        val allDone = parsed.isNotEmpty() && parsed.all { it.done }
        viewModelScope.launch {
            firestoreRepo.updateTaskSteps(currentUserId, task.id, parsed, allDone)
        }
    }

    fun toggleTaskCompleted(task: AssistantTask) {
        viewModelScope.launch {
            firestoreRepo.toggleTaskCompleted(currentUserId, task.id, !task.completed)
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            firestoreRepo.deleteTask(currentUserId, taskId)
        }
    }

    // --- Settings ---

    fun updateTheme(theme: ThemePreference) {
        viewModelScope.launch { prefsRepo.setThemePreference(theme) }
    }

    fun updateLanguage(language: AssistantLanguage) {
        viewModelScope.launch {
            prefsRepo.setPreferredLanguage(language)
            firestoreRepo.updateProfileLanguage(currentUserId, language)
        }
    }

    fun updateVoiceOutput(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setVoiceOutputEnabled(enabled) }
    }

    fun updateWakeWord(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setWakeWordModeEnabled(enabled) }
    }

    fun updateSpeechRate(rate: Float) {
        viewModelScope.launch { prefsRepo.setSpeechRate(rate) }
    }
}
