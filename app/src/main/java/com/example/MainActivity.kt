package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.AzkAiService
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.preferences.UserSettings
import com.example.data.remote.WebSearchService
import com.example.data.repository.FirestoreRepository
import com.example.platform.ContactLookupHelper
import com.example.platform.VoiceAssistantManager
import com.example.security.configureAppCheck
import com.example.ui.AzkViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.screens.AssistantChatScreen
import com.example.ui.screens.PhoneHubSettingsScreen
import com.example.ui.screens.ResearchScreen
import com.example.ui.screens.TasksStudioScreen
import com.example.ui.theme.AzkAiTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class AzkTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    CHAT("Assistant", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_assistant"),
    SEARCH("Search", Icons.Rounded.Public, Icons.Outlined.Public, "nav_search"),
    TASKS("Tasks", Icons.Rounded.School, Icons.Outlined.School, "nav_tasks"),
    CONTROL("Control", Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_control")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mandatory: configure App Check with launch intent before setContent, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val prefsRepo = remember(context) { UserPreferencesRepository(context.applicationContext) }
            val settings by prefsRepo.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

            AzkAiTheme(themePreference = settings.themePreference) {
                AppContent(prefsRepo = prefsRepo, settings = settings)
            }
        }
    }
}

@Composable
fun AppContent(
    prefsRepo: UserPreferencesRepository,
    settings: UserSettings,
    auth: FirebaseAuth = Firebase.auth
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var autoSignInAttempted by remember { mutableStateOf(false) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(currentUser) {
        if (currentUser == null && !autoSignInAttempted) {
            autoSignInAttempted = true
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = auth.currentUser },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = auth.currentUser })
    } else {
        key(user.uid) {
            AzkAuthenticatedShell(
                currentUserId = user.uid,
                userDisplayName = user.displayName ?: "AzK User",
                userEmail = user.email,
                prefsRepo = prefsRepo,
                settings = settings,
                onSignedOut = { currentUser = null }
            )
        }
    }
}

@Composable
private fun AzkAuthenticatedShell(
    currentUserId: String,
    userDisplayName: String,
    userEmail: String?,
    prefsRepo: UserPreferencesRepository,
    settings: UserSettings,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: AzkViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AzkViewModel(
                    currentUserId = currentUserId,
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    firestoreRepo = FirestoreRepository(db),
                    aiService = AzkAiService(),
                    webSearchService = WebSearchService(),
                    prefsRepo = prefsRepo
                )
            }
        }
    )

    val voiceManager = remember(currentUserId) {
        VoiceAssistantManager(context.applicationContext) { transcript ->
            viewModel.sendMessage(
                userPrompt = transcript,
                lookupContacts = { name -> ContactLookupHelper.findContactsByName(context, name) }
            )
        }
    }

    DisposableEffect(voiceManager) {
        voiceManager.initTts()
        onDispose { voiceManager.destroy() }
    }

    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val selectedConversationId by viewModel.selectedConversationId.collectAsStateWithLifecycle()
    val chatTurnState by viewModel.chatTurnState.collectAsStateWithLifecycle()
    val pendingAction by viewModel.pendingAction.collectAsStateWithLifecycle()
    val agentStepsPreview by viewModel.agentStepsPreview.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val studyState by viewModel.studyState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val lastSpokenReply by viewModel.lastSpokenReply.collectAsStateWithLifecycle()

    val voiceState by voiceManager.voiceState.collectAsStateWithLifecycle()
    val isSpeaking by voiceManager.isSpeaking.collectAsStateWithLifecycle()

    LaunchedEffect(lastSpokenReply) {
        val reply = lastSpokenReply ?: return@LaunchedEffect
        if (settings.voiceOutputEnabled) {
            voiceManager.speak(reply.first, reply.second)
        }
        viewModel.consumeSpokenReply()
    }

    LaunchedEffect(settings.speechRate) {
        voiceManager.updateSpeechRate(settings.speechRate)
    }

    LaunchedEffect(settings.wakeWordModeEnabled, settings.preferredLanguage) {
        if (settings.wakeWordModeEnabled && voiceManager.hasAudioPermission()) {
            voiceManager.setWakeWordMode(true, settings.preferredLanguage)
        }
    }

    var selectedTab by remember { mutableStateOf(AzkTab.CHAT) }
    var pendingSearchQuery by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusBanner()
    }

    BackHandler(enabled = selectedTab != AzkTab.CHAT) {
        selectedTab = AzkTab.CHAT
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 720.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        modifier = Modifier.navigationBarsPadding(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        AzkTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        AzkTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (selectedTab) {
                        AzkTab.CHAT -> AssistantChatScreen(
                            viewModel = viewModel,
                            voiceManager = voiceManager,
                            messagesState = messagesState,
                            conversationsState = conversationsState,
                            selectedConversationId = selectedConversationId,
                            chatTurnState = chatTurnState,
                            pendingAction = pendingAction,
                            agentStepsPreview = agentStepsPreview,
                            voiceState = voiceState,
                            isSpeaking = isSpeaking,
                            preferredLanguage = settings.preferredLanguage,
                            voiceOutputEnabled = settings.voiceOutputEnabled,
                            onOpenResearchWithQuery = { q ->
                                pendingSearchQuery = q
                                selectedTab = AzkTab.SEARCH
                            }
                        )

                        AzkTab.SEARCH -> ResearchScreen(
                            viewModel = viewModel,
                            searchState = searchState,
                            initialQuery = pendingSearchQuery,
                            onConsumeInitialQuery = { pendingSearchQuery = null }
                        )

                        AzkTab.TASKS -> TasksStudioScreen(
                            viewModel = viewModel,
                            tasksState = tasksState,
                            studyState = studyState
                        )

                        AzkTab.CONTROL -> PhoneHubSettingsScreen(
                            viewModel = viewModel,
                            voiceManager = voiceManager,
                            settings = settings,
                            userEmail = userEmail,
                            pendingAction = pendingAction,
                            onSignedOut = onSignedOut
                        )
                    }
                }
            }
        }
    }
}
