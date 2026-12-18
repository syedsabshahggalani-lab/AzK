package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.PendingDeviceAction

@Composable
fun FuturisticOrb(
    isListening: Boolean,
    isThinking: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp,
    onClick: (() -> Unit)? = null
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val transition = rememberInfiniteTransition(label = "azk_orb")
    val rotationAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isThinking || isListening) 3200 else 9000,
                easing = LinearEasing
            )
        ),
        label = "orb_rotation"
    )
    val pulseScale by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isListening || isSpeaking) 550 else 1800,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )

    val dynamicBoost = if (isListening) 1f + (rmsLevel * 0.22f) else pulseScale

    Box(
        modifier = modifier
            .size(size)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                        .semantics { contentDescription = "Activate AzK AI voice assistant" }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.minDimension / 2f) * 0.62f * dynamicBoost

            // Ambient neural aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (isListening) tertiary else primary).copy(alpha = 0.38f),
                        secondary.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = this.size.minDimension / 2f
                ),
                center = center,
                radius = this.size.minDimension / 2f
            )

            // Outer rotating orbital ring
            rotate(degrees = rotationAngle, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(primary, secondary, tertiary, primary)
                    ),
                    startAngle = 0f,
                    sweepAngle = 250f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseRadius * 1.18f, center.y - baseRadius * 1.18f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 2.36f, baseRadius * 2.36f),
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Counter-rotating inner ring
            rotate(degrees = -rotationAngle * 1.4f, pivot = center) {
                drawArc(
                    color = (if (isListening) tertiary else secondary).copy(alpha = 0.85f),
                    startAngle = 45f,
                    sweepAngle = 190f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseRadius * 0.94f, center.y - baseRadius * 0.94f),
                    size = androidx.compose.ui.geometry.Size(baseRadius * 1.88f, baseRadius * 1.88f),
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Core glowing sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.92f),
                        if (isListening) tertiary else primary,
                        secondary.copy(alpha = 0.9f)
                    ),
                    center = Offset(center.x - baseRadius * 0.2f, center.y - baseRadius * 0.2f),
                    radius = baseRadius * 0.85f
                ),
                center = center,
                radius = baseRadius * 0.68f
            )
        }

        Icon(
            imageVector = when {
                isListening -> Icons.Rounded.Stop
                else -> Icons.Rounded.Mic
            },
            contentDescription = if (isListening) "Stop listening" else "Tap to speak",
            tint = Color(0xFF04101C),
            modifier = Modifier.size(size * 0.24f)
        )
    }
}

@Composable
fun LargeMicrophoneFab(
    isListening: Boolean,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "mic_fab_pulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.12f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isListening) 450 else 1600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mic_pulse"
    )
    val bgColor = if (isListening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val fgColor = if (isListening) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary

    Box(
        modifier = modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        bgColor,
                        MaterialTheme.colorScheme.secondary
                    )
                )
            )
            .border(
                width = (if (isListening) 2.5.dp else 1.dp),
                color = Color.White.copy(alpha = if (isListening) (0.5f + rmsLevel * 0.5f) else 0.35f),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag("large_mic_button"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = if (isListening) "Stop voice input" else "Start voice input",
            tint = fgColor,
            modifier = Modifier.size((28f * pulse).dp)
        )
    }
}

@Composable
fun ActionConfirmationCard(
    action: PendingDeviceAction,
    onUpdateRecipient: (String) -> Unit,
    onUpdatePhone: (String) -> Unit,
    onUpdateMessage: (String) -> Unit,
    onPickContact: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("action_confirmation_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        ),
        tonalElevation = 4.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = action.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = action.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel action"
                    )
                }
            }

            when (action) {
                is PendingDeviceAction.ComposeSms -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = action.phoneNumber,
                            onValueChange = onUpdatePhone,
                            label = { Text("Phone Number") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onPickContact,
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Rounded.Contacts, contentDescription = "Pick contact", modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = action.messageBody,
                        onValueChange = onUpdateMessage,
                        label = { Text("SMS Message") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is PendingDeviceAction.ComposeWhatsApp -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = action.phoneNumber,
                            onValueChange = onUpdatePhone,
                            label = { Text("Phone (optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onPickContact,
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Rounded.Contacts, contentDescription = "Pick contact", modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = action.messageBody,
                        onValueChange = onUpdateMessage,
                        label = { Text("WhatsApp Draft") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is PendingDeviceAction.DialCall -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = action.phoneNumber,
                            onValueChange = onUpdatePhone,
                            label = { Text("Phone Number") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onPickContact,
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Rounded.Contacts, contentDescription = "Pick contact", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                is PendingDeviceAction.ComposeSocialPost -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = action.content,
                        onValueChange = onUpdateMessage,
                        label = { Text("${action.platform} Post Draft") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                else -> Unit
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_device_action_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (action.requiresConfirmation) "Confirm & Open" else "Open Now")
                }
            }
        }
    }
}
