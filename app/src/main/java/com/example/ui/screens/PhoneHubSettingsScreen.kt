package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.model.AssistantLanguage
import com.example.data.model.PendingDeviceAction
import com.example.data.preferences.UserSettings
import com.example.platform.ContactLookupHelper
import com.example.platform.DeviceActionExecutor
import com.example.platform.VoiceAssistantManager
import com.example.ui.AzkViewModel
import com.example.ui.auth.signOutUser
import com.example.ui.components.ActionConfirmationCard
import com.example.ui.theme.ThemePreference

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneHubSettingsScreen(
    viewModel: AzkViewModel,
    voiceManager: VoiceAssistantManager,
    settings: UserSettings,
    userEmail: String?,
    pendingAction: PendingDeviceAction?,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var micGranted by remember { mutableStateOf(voiceManager.hasAudioPermission()) }
    var contactsGranted by remember { mutableStateOf(ContactLookupHelper.hasReadContactsPermission(context)) }
    var socialDraft by remember { mutableStateOf("") }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        if (granted) {
            viewModel.updateWakeWord(true)
            voiceManager.setWakeWordMode(true, settings.preferredLanguage)
        } else {
            viewModel.updateWakeWord(false)
            viewModel.reportActionOutcome("Microphone permission is needed for \"Hey AzK\" hands-free listening.")
        }
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        contactsGranted = granted
        viewModel.reportActionOutcome(
            if (granted) "Contacts access granted for quick name lookup."
            else "Contacts permission denied. You can still use the system contact picker when confirming messages."
        )
    }

    val launchInstantAction: (PendingDeviceAction) -> Unit = { action ->
        val res = DeviceActionExecutor.execute(context, action)
        viewModel.reportActionOutcome(res.message)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "hub_title") {
                Text(
                    text = "Control & Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Device shortcuts, social media drafts, voice settings & security controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (pendingAction != null) {
                item(key = "hub_pending_action") {
                    ActionConfirmationCard(
                        action = pendingAction,
                        onUpdateRecipient = { viewModel.updatePendingActionDetails(recipientName = it) },
                        onUpdatePhone = { viewModel.updatePendingActionDetails(phoneNumber = it) },
                        onUpdateMessage = { viewModel.updatePendingActionDetails(messageBody = it) },
                        onPickContact = {
                            viewModel.reportActionOutcome("Use the Chat tab or enter the phone number directly.")
                        },
                        onConfirm = {
                            val res = DeviceActionExecutor.execute(context, pendingAction)
                            viewModel.reportActionOutcome(res.message)
                            viewModel.dismissPendingAction()
                        },
                        onDismiss = { viewModel.dismissPendingAction() }
                    )
                }
            }

            // 1. Android Phone Control & Quick Apps
            item(key = "phone_control") {
                SectionCard(
                    icon = Icons.Rounded.Apps,
                    title = "Android Phone Control"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickControlChip("YouTube", Icons.Rounded.Public) {
                            launchInstantAction(
                                PendingDeviceAction.OpenApp("Open YouTube", "", "YouTube", "com.google.android.youtube", "https://m.youtube.com")
                            )
                        }
                        QuickControlChip("Chrome", Icons.Rounded.Public) {
                            launchInstantAction(
                                PendingDeviceAction.OpenApp("Open Chrome", "", "Chrome", "com.android.chrome", "https://www.google.com")
                            )
                        }
                        QuickControlChip("WhatsApp", Icons.Rounded.Sms) {
                            launchInstantAction(
                                PendingDeviceAction.OpenApp("Open WhatsApp", "", "WhatsApp", "com.whatsapp", "https://web.whatsapp.com")
                            )
                        }
                        QuickControlChip("Settings", Icons.Rounded.Settings) {
                            launchInstantAction(
                                PendingDeviceAction.OpenSettings("Settings", "", Settings.ACTION_SETTINGS)
                            )
                        }
                        QuickControlChip("Wi-Fi", Icons.Rounded.Wifi) {
                            launchInstantAction(
                                PendingDeviceAction.OpenSettings(
                                    "Wi-Fi Settings",
                                    "",
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q)
                                        Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
                                )
                            )
                        }
                        QuickControlChip("Bluetooth", Icons.Rounded.Bluetooth) {
                            launchInstantAction(
                                PendingDeviceAction.OpenSettings("Bluetooth Settings", "", Settings.ACTION_BLUETOOTH_SETTINGS)
                            )
                        }
                        QuickControlChip("Set Alarm", Icons.Rounded.Alarm) {
                            viewModel.queueDeviceAction(
                                PendingDeviceAction.SetAlarm("Set Morning Alarm (07:00)", "Confirm to open Clock", 7, 0, "AzK Alarm")
                            )
                        }
                        QuickControlChip("5m Timer", Icons.Rounded.Timer) {
                            viewModel.queueDeviceAction(
                                PendingDeviceAction.SetTimer("Set 5-Minute Timer", "Confirm to open Clock", 300, "AzK Focus Timer")
                            )
                        }
                        QuickControlChip("Dialer", Icons.Rounded.Call) {
                            viewModel.queueDeviceAction(
                                PendingDeviceAction.DialCall("Open Phone Dialer", "Confirmation required before dialing", "", "")
                            )
                        }
                        QuickControlChip("Draft SMS", Icons.Rounded.Sms) {
                            viewModel.queueDeviceAction(
                                PendingDeviceAction.ComposeSms("Compose SMS", "Review recipient and message", "", "", "")
                            )
                        }
                    }
                }
            }

            // 2. Social Media Manager (Confirmation-Gated)
            item(key = "social_media_hub") {
                SectionCard(
                    icon = Icons.Rounded.Share,
                    title = "Social Media Platforms (Confirmation-Gated)"
                ) {
                    OutlinedTextField(
                        value = socialDraft,
                        onValueChange = { socialDraft = it },
                        label = { Text("Draft a post or message to share") },
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("social_draft_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("WhatsApp", "Telegram", "Instagram", "X", "Facebook", "LinkedIn").forEach { platform ->
                            QuickControlChip(platform, Icons.Rounded.Share) {
                                viewModel.queueDeviceAction(
                                    DeviceActionExecutor.buildSocialQuickAction(platform, socialDraft)
                                )
                            }
                        }
                    }
                }
            }

            // 3. Voice Assistant & Wake Word Settings
            item(key = "voice_settings") {
                SectionCard(
                    icon = Icons.Rounded.RecordVoiceOver,
                    title = "Voice Assistant & \"Hey AzK\""
                ) {
                    SettingSwitchRow(
                        title = "Spoken AI Responses",
                        subtitle = "Read AzK AI answers aloud in English, Urdu, Hindi, or Punjabi",
                        checked = settings.voiceOutputEnabled,
                        onCheckedChange = {
                            if (!it) voiceManager.stopSpeaking()
                            viewModel.updateVoiceOutput(it)
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    SettingSwitchRow(
                        title = "\"Hey AzK\" Hands-Free Mode",
                        subtitle = "Listens only while AzK AI is open with a visible indicator. Background screen-off wake word requires OS/OEM DSP privileges on Android.",
                        checked = settings.wakeWordModeEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                if (voiceManager.hasAudioPermission()) {
                                    viewModel.updateWakeWord(true)
                                    voiceManager.setWakeWordMode(true, settings.preferredLanguage)
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            } else {
                                viewModel.updateWakeWord(false)
                                voiceManager.setWakeWordMode(false, settings.preferredLanguage)
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Voice Speech Rate (${String.format("%.1fx", settings.speechRate)})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = settings.speechRate,
                        onValueChange = {
                            viewModel.updateSpeechRate(it)
                            voiceManager.updateSpeechRate(it)
                        },
                        valueRange = 0.7f..1.4f
                    )
                }
            }

            // 4. Personal Settings: Theme & Language
            item(key = "appearance_language") {
                SectionCard(
                    icon = Icons.Rounded.DarkMode,
                    title = "Theme & Language"
                ) {
                    Text(
                        text = "Appearance",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemePreference.entries.forEach { pref ->
                            FilterChip(
                                selected = settings.themePreference == pref,
                                onClick = { viewModel.updateTheme(pref) },
                                label = { Text(pref.label) },
                                modifier = Modifier.testTag("theme_chip_${pref.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Preferred Language", style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistantLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.preferredLanguage == lang,
                                onClick = { viewModel.updateLanguage(lang) },
                                label = { Text(lang.nativeLabel) }
                            )
                        }
                    }
                }
            }

            // 5. Security, Permissions & Account
            item(key = "security_privacy") {
                SectionCard(
                    icon = Icons.Rounded.Security,
                    title = "Security & Device Protection"
                ) {
                    PermissionStatusRow(
                        icon = Icons.Rounded.Mic,
                        name = "Microphone (Voice Commands)",
                        granted = micGranted,
                        actionLabel = if (micGranted) "Granted" else "Grant",
                        onAction = {
                            if (!micGranted) micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    PermissionStatusRow(
                        icon = Icons.Rounded.Contacts,
                        name = "Contacts Lookup (Optional)",
                        granted = contactsGranted,
                        actionLabel = if (contactsGranted) "Granted" else "Grant",
                        onAction = {
                            if (!contactsGranted) contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AzK Security Guarantees", style = MaterialTheme.typography.labelLarge)
                            }
                            Text(
                                text = "• Never silently records audio or monitors background activity.\n• Never sends SMS, WhatsApp, social posts, or places calls without your tap confirmation.\n• Uses Firebase App Check + Google Sign-In for encrypted user-isolated data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Review Android App Permissions")
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = "Signed in as $userEmail",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Button(
                        onClick = {
                            voiceManager.destroy()
                            signOutUser(credentialManager, scope, onSignedOut)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun QuickControlChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    name: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(8.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(
            onClick = onAction,
            enabled = !granted,
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(actionLabel)
        }
    }
}
