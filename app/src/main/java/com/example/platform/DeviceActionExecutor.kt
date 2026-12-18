package com.example.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.data.model.AgentPlanResult
import com.example.data.model.PendingDeviceAction

data class ActionExecutionResult(
    val success: Boolean,
    val message: String
)

object DeviceActionExecutor {

    private data class KnownApp(
        val displayName: String,
        val packageName: String,
        val fallbackUrl: String? = null
    )

    private val knownApps = mapOf(
        "youtube" to KnownApp("YouTube", "com.google.android.youtube", "https://m.youtube.com"),
        "chrome" to KnownApp("Chrome", "com.android.chrome", "https://www.google.com"),
        "whatsapp" to KnownApp("WhatsApp", "com.whatsapp", "https://web.whatsapp.com"),
        "instagram" to KnownApp("Instagram", "com.instagram.android", "https://www.instagram.com"),
        "x" to KnownApp("X (Twitter)", "com.twitter.android", "https://x.com"),
        "twitter" to KnownApp("X (Twitter)", "com.twitter.android", "https://x.com"),
        "facebook" to KnownApp("Facebook", "com.facebook.katana", "https://www.facebook.com"),
        "telegram" to KnownApp("Telegram", "org.telegram.messenger", "https://web.telegram.org"),
        "linkedin" to KnownApp("LinkedIn", "com.linkedin.android", "https://www.linkedin.com"),
        "gmail" to KnownApp("Gmail", "com.google.android.gm", "https://mail.google.com"),
        "clock" to KnownApp("Clock", "com.google.android.deskclock", null),
        "settings" to KnownApp("Settings", "com.android.settings", null)
    )

    fun toPendingAction(plan: AgentPlanResult): PendingDeviceAction? {
        return when (plan.actionType) {
            "open_app" -> {
                val rawKey = plan.targetApp?.trim()?.lowercase().orEmpty()
                if (rawKey == "settings") {
                    return PendingDeviceAction.OpenSettings(
                        title = "Open Android Settings",
                        subtitle = "Launch the system Settings app",
                        settingsAction = Settings.ACTION_SETTINGS
                    )
                }
                if (rawKey == "camera") {
                    return PendingDeviceAction.OpenApp(
                        title = "Open Camera",
                        subtitle = "Launch the device camera app",
                        appName = "Camera",
                        packageName = "camera_intent"
                    )
                }
                val known = knownApps[rawKey]
                val appName = known?.displayName ?: (plan.targetApp?.replaceFirstChar { it.uppercase() } ?: "App")
                val pkg = known?.packageName ?: rawKey
                PendingDeviceAction.OpenApp(
                    title = "Open $appName",
                    subtitle = if (known != null) "Launch $appName on your device" else "Attempt to launch $appName",
                    appName = appName,
                    packageName = pkg,
                    fallbackWebUrl = known?.fallbackUrl,
                    requiresConfirmation = false
                )
            }

            "open_settings" -> {
                val target = plan.settingsTarget?.trim()?.lowercase().orEmpty()
                val (label, action) = resolveSettingsAction(target)
                PendingDeviceAction.OpenSettings(
                    title = "Open $label",
                    subtitle = "Open Android $label panel",
                    settingsAction = action,
                    requiresConfirmation = false
                )
            }

            "set_alarm" -> {
                val hour = (plan.alarmHour ?: 7).coerceIn(0, 23)
                val minute = (plan.alarmMinute ?: 0).coerceIn(0, 59)
                val label = plan.alarmLabel ?: "AzK AI Alarm"
                val formatted = String.format("%02d:%02d", hour, minute)
                PendingDeviceAction.SetAlarm(
                    title = "Set Alarm for $formatted",
                    subtitle = "Label: $label (requires your confirmation)",
                    hour = hour,
                    minute = minute,
                    label = label,
                    requiresConfirmation = true
                )
            }

            "set_timer" -> {
                val seconds = (plan.timerSeconds ?: 60).coerceAtLeast(1)
                val label = plan.alarmLabel ?: "AzK AI Timer"
                val mins = seconds / 60
                val secs = seconds % 60
                val formatted = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                PendingDeviceAction.SetTimer(
                    title = "Set Timer ($formatted)",
                    subtitle = "Label: $label (requires your confirmation)",
                    seconds = seconds,
                    label = label,
                    requiresConfirmation = true
                )
            }

            "compose_sms" -> {
                val recipient = plan.recipientName.orEmpty().ifBlank { plan.phoneNumber.orEmpty() }
                val body = plan.messageBody.orEmpty()
                PendingDeviceAction.ComposeSms(
                    title = if (recipient.isNotBlank()) "Draft SMS to $recipient" else "Draft SMS Message",
                    subtitle = "Review recipient and text before opening Messages",
                    phoneNumber = plan.phoneNumber.orEmpty(),
                    recipientName = recipient,
                    messageBody = body,
                    requiresConfirmation = true
                )
            }

            "compose_whatsapp" -> {
                val recipient = plan.recipientName.orEmpty().ifBlank { plan.phoneNumber.orEmpty() }
                val body = plan.messageBody.orEmpty()
                PendingDeviceAction.ComposeWhatsApp(
                    title = if (recipient.isNotBlank()) "Draft WhatsApp to $recipient" else "Draft WhatsApp Message",
                    subtitle = "Review recipient and message before opening WhatsApp",
                    phoneNumber = plan.phoneNumber.orEmpty(),
                    recipientName = recipient,
                    messageBody = body,
                    requiresConfirmation = true
                )
            }

            "dial_call" -> {
                val recipient = plan.recipientName.orEmpty().ifBlank { plan.phoneNumber.orEmpty() }
                PendingDeviceAction.DialCall(
                    title = if (recipient.isNotBlank()) "Call $recipient" else "Open Phone Dialer",
                    subtitle = "Opens the system dialer for confirmation (never dials silently)",
                    phoneNumber = plan.phoneNumber.orEmpty(),
                    recipientName = recipient,
                    requiresConfirmation = true
                )
            }

            "compose_social" -> {
                val rawPlatform = (plan.socialPlatform ?: plan.targetApp ?: "Social Media").trim()
                val key = rawPlatform.lowercase()
                val known = knownApps[key]
                val content = plan.messageBody.orEmpty()
                val fallback = when (key) {
                    "x", "twitter" -> "https://twitter.com/intent/tweet?text=${Uri.encode(content)}"
                    "telegram" -> "https://t.me/share/url?text=${Uri.encode(content)}"
                    "linkedin" -> "https://www.linkedin.com/feed/"
                    "facebook" -> "https://www.facebook.com/"
                    "instagram" -> "https://www.instagram.com/"
                    else -> known?.fallbackUrl ?: "https://www.google.com"
                }
                PendingDeviceAction.ComposeSocialPost(
                    title = "Draft Post for ${known?.displayName ?: rawPlatform}",
                    subtitle = "Review draft before sharing to ${known?.displayName ?: rawPlatform}",
                    platform = known?.displayName ?: rawPlatform,
                    packageName = known?.packageName,
                    content = content,
                    fallbackUrl = fallback,
                    requiresConfirmation = true
                )
            }

            "open_url" -> {
                val url = plan.url?.takeIf { it.startsWith("http") } ?: return null
                PendingDeviceAction.OpenWebUrl(
                    title = "Open Website",
                    subtitle = url,
                    url = url,
                    requiresConfirmation = false
                )
            }

            else -> null
        }
    }

    private fun resolveSettingsAction(target: String): Pair<String, String> = when {
        "wifi" in target || "wi-fi" in target -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "Wi-Fi Panel" to Settings.Panel.ACTION_WIFI
            } else {
                "Wi-Fi Settings" to Settings.ACTION_WIFI_SETTINGS
            }
        }
        "bluetooth" in target -> "Bluetooth Settings" to Settings.ACTION_BLUETOOTH_SETTINGS
        "display" in target || "bright" in target -> "Display Settings" to Settings.ACTION_DISPLAY_SETTINGS
        "sound" in target || "volume" in target -> "Sound Settings" to Settings.ACTION_SOUND_SETTINGS
        "location" in target || "gps" in target -> "Location Settings" to Settings.ACTION_LOCATION_SOURCE_SETTINGS
        "app" in target -> "App Settings" to Settings.ACTION_APPLICATION_SETTINGS
        "battery" in target -> "Battery Settings" to Intent.ACTION_POWER_USAGE_SUMMARY
        else -> "Device Settings" to Settings.ACTION_SETTINGS
    }

    fun execute(context: Context, action: PendingDeviceAction): ActionExecutionResult {
        return try {
            when (action) {
                is PendingDeviceAction.OpenApp -> executeOpenApp(context, action)
                is PendingDeviceAction.OpenSettings -> {
                    val intent = Intent(action.settingsAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                        ActionExecutionResult(true, "Opened ${action.title}.")
                    } else {
                        val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(fallback)
                        ActionExecutionResult(true, "Opened main Android Settings (specific panel unavailable on this device).")
                    }
                }
                is PendingDeviceAction.SetAlarm -> {
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, action.hour)
                        putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
                        putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                        ActionExecutionResult(true, "Opened Clock to confirm your ${String.format("%02d:%02d", action.hour, action.minute)} alarm.")
                    } else {
                        ActionExecutionResult(false, "No Clock app supporting alarms was found on this device.")
                    }
                }
                is PendingDeviceAction.SetTimer -> {
                    val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, action.seconds)
                        putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                        ActionExecutionResult(true, "Opened Clock to start the ${action.seconds}s timer.")
                    } else {
                        ActionExecutionResult(false, "No Clock app supporting timers was found on this device.")
                    }
                }
                is PendingDeviceAction.ComposeSms -> {
                    val uri = Uri.parse("smsto:${Uri.encode(action.phoneNumber)}")
                    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                        putExtra("sms_body", action.messageBody)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                        ActionExecutionResult(true, "Opened Messages with your drafted SMS. Tap Send in Messages to deliver.")
                    } else {
                        ActionExecutionResult(false, "No SMS app is configured on this device.")
                    }
                }
                is PendingDeviceAction.ComposeWhatsApp -> {
                    val digits = action.phoneNumber.filter { it.isDigit() || it == '+' }.removePrefix("+")
                    val waInstalled = context.packageManager.getLaunchIntentForPackage("com.whatsapp") != null
                    if (digits.isNotBlank()) {
                        val waUri = Uri.parse("https://wa.me/$digits?text=${Uri.encode(action.messageBody)}")
                        val intent = Intent(Intent.ACTION_VIEW, waUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        ActionExecutionResult(
                            true,
                            if (waInstalled) "Opened WhatsApp chat with your drafted message."
                            else "WhatsApp app is not installed; opened WhatsApp web link in browser."
                        )
                    } else if (waInstalled) {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            setPackage("com.whatsapp")
                            putExtra(Intent.EXTRA_TEXT, action.messageBody)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(sendIntent)
                        ActionExecutionResult(true, "Opened WhatsApp to choose a contact for your drafted message.")
                    } else {
                        ActionExecutionResult(false, "WhatsApp is not installed on this device, and no phone number was provided.")
                    }
                }
                is PendingDeviceAction.DialCall -> {
                    if (action.phoneNumber.isBlank()) {
                        val intent = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        ActionExecutionResult(true, "Opened Phone Dialer.")
                    } else {
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(action.phoneNumber)}")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (intent.resolveActivity(context.packageManager) != null) {
                            context.startActivity(intent)
                            ActionExecutionResult(true, "Opened Phone Dialer with ${action.phoneNumber}. Confirm call in dialer.")
                        } else {
                            ActionExecutionResult(false, "No Phone Dialer app is available on this device.")
                        }
                    }
                }
                is PendingDeviceAction.ComposeSocialPost -> {
                    val pkg = action.packageName
                    val installed = pkg != null && context.packageManager.getLaunchIntentForPackage(pkg) != null
                    if (installed) {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            setPackage(pkg)
                            putExtra(Intent.EXTRA_TEXT, action.content)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (sendIntent.resolveActivity(context.packageManager) != null) {
                            context.startActivity(sendIntent)
                            ActionExecutionResult(true, "Opened ${action.platform} with your drafted post.")
                        } else {
                            val launch = context.packageManager.getLaunchIntentForPackage(pkg)!!
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(launch)
                            ActionExecutionResult(true, "Opened ${action.platform}. Paste your drafted post to publish.")
                        }
                    } else {
                        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(action.fallbackUrl))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(webIntent)
                        ActionExecutionResult(true, "${action.platform} app is not installed; opened ${action.platform} in browser.")
                    }
                }
                is PendingDeviceAction.OpenWebUrl -> {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(action.url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    ActionExecutionResult(true, "Opened ${action.url}")
                }
            }
        } catch (e: Exception) {
            ActionExecutionResult(false, "Could not execute action: ${e.localizedMessage ?: "Unsupported on this device"}")
        }
    }

    private fun executeOpenApp(context: Context, action: PendingDeviceAction.OpenApp): ActionExecutionResult {
        if (action.packageName == "camera_intent") {
            val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (camIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(camIntent)
                ActionExecutionResult(true, "Opened Camera.")
            } else {
                ActionExecutionResult(false, "No Camera app is available on this device.")
            }
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(action.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            return ActionExecutionResult(true, "Launched ${action.appName}.")
        }

        if (action.packageName == "com.google.android.deskclock") {
            val altClock = context.packageManager.getLaunchIntentForPackage("com.android.deskclock")
            if (altClock != null) {
                altClock.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(altClock)
                return ActionExecutionResult(true, "Launched Clock.")
            }
        }

        val fallbackUrl = action.fallbackWebUrl
        if (!fallbackUrl.isNullOrBlank()) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (browserIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(browserIntent)
                return ActionExecutionResult(
                    true,
                    "${action.appName} app is not installed on this device; opened ${action.appName} on the web instead."
                )
            }
        }

        return ActionExecutionResult(
            false,
            "${action.appName} is not installed on this device and no fallback handler was found."
        )
    }

    fun buildSocialQuickAction(platformName: String, draftText: String): PendingDeviceAction.ComposeSocialPost {
        val key = platformName.trim().lowercase()
        val known = knownApps[key]
        val fallback = when (key) {
            "x", "twitter" -> "https://twitter.com/intent/tweet?text=${Uri.encode(draftText)}"
            "telegram" -> "https://t.me/share/url?text=${Uri.encode(draftText)}"
            "whatsapp" -> "https://wa.me/?text=${Uri.encode(draftText)}"
            else -> known?.fallbackUrl ?: "https://www.google.com"
        }
        return PendingDeviceAction.ComposeSocialPost(
            title = "Share to ${known?.displayName ?: platformName}",
            subtitle = "Confirm before opening ${known?.displayName ?: platformName}",
            platform = known?.displayName ?: platformName,
            packageName = known?.packageName,
            content = draftText,
            fallbackUrl = fallback,
            requiresConfirmation = true
        )
    }
}
