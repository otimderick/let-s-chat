package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.ChatRoom
import com.example.data.model.RoomAccent
import com.example.data.repository.PulseChatRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PulseAmber
import com.example.ui.theme.PulseCoral
import com.example.ui.theme.PulseMint
import com.example.ui.theme.SignalIndigo
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun openLinkInChrome(
    context: Context,
    rawUrl: String,
    onError: (String) -> Unit = {}
) {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
        onError("Add an https:// URL to open in Chrome")
        return
    }
    val uri = Uri.parse(trimmed)
    val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.android.chrome")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(chromeIntent)
    } catch (_: ActivityNotFoundException) {
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(fallbackIntent)
        } catch (_: ActivityNotFoundException) {
            onError("No browser app found to open link")
        }
    }
}

fun accentColorFor(accent: RoomAccent): Color = when (accent) {
    RoomAccent.CYAN -> PulseMint
    RoomAccent.INDIGO -> SignalIndigo
    RoomAccent.CORAL -> PulseCoral
    RoomAccent.AMBER -> PulseAmber
}

fun formatPulseTimestamp(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "Just now"
    val now = Date()
    val diffMs = (now.time - date.time).coerceAtLeast(0L)
    return when {
        diffMs < 60_000L -> "Just now"
        diffMs < 3_600_000L -> "${diffMs / 60_000L}m ago"
        diffMs < 86_400_000L -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(date)
    }
}

@Composable
fun PulseAvatar(
    name: String,
    photoUrl: String? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val initials = remember(name) {
        name.trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "P" }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.9f),
                        accentColor.copy(alpha = 0.45f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "$name avatar",
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF06111B)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateRoomDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, topic: String, accent: RoomAccent) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var selectedAccent by remember { mutableStateOf(RoomAccent.CYAN) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "New Pulse Room",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("Room name") },
                    placeholder = { Text("e.g., Design Sync") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_room_name_input")
                )
                OutlinedTextField(
                    value = topic,
                    onValueChange = { if (it.length <= 120) topic = it },
                    label = { Text("Topic (optional)") },
                    placeholder = { Text("What are you pulsing about?") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_room_topic_input")
                )
                Text(
                    text = "Pulse Accent",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoomAccent.entries.forEach { accent ->
                        val color = accentColorFor(accent)
                        val selected = accent == selectedAccent
                        FilterChip(
                            selected = selected,
                            onClick = { selectedAccent = accent },
                            label = { Text(accent.label.substringAfter(" ")) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                )
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim(), topic.trim(), selectedAccent) },
                enabled = name.isNotBlank() && !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_create_room_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Create Room")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun JoinRoomDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onJoin: (code: String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    val normalized = code.trim().uppercase()

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = "Join Room by Code",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the 6-character invite code shared by a room member.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        val filtered = input.uppercase().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                        if (filtered.length <= 16) code = filtered
                    },
                    label = { Text("Invite code") },
                    placeholder = { Text("e.g., X7K9P2") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = com.example.ui.theme.JetBrainsMonoFontFamily
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("join_room_code_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoin(normalized) },
                enabled = normalized.length >= 4 && !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_join_room_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Join Room")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartNewWebDialog(
    rooms: List<ChatRoom>,
    preselectedRoom: ChatRoom? = null,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (label: String, linkedRoom: ChatRoom?, shareToRoom: Boolean, customBaseUrl: String) -> Unit
) {
    val presets = remember {
        listOf("Chrome • Laptop", "Desktop Studio", "Tablet Browser", "Workstation Web")
    }
    var label by remember { mutableStateOf(presets.first()) }
    var webBaseUrl by remember { mutableStateOf("") }
    var selectedRoom by remember(preselectedRoom) { mutableStateOf(preselectedRoom) }
    var shareToRoom by remember(preselectedRoom) { mutableStateOf(preselectedRoom != null) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Start a New Web",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Launch a live, cloud-synced Chrome Web link with a pairing code.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = label == preset,
                            onClick = { label = preset },
                            label = { Text(preset, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = if (label == preset) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                { Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { if (it.length <= 60) label = it },
                    label = { Text("Browser or device label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("web_session_label_input")
                )

                OutlinedTextField(
                    value = webBaseUrl,
                    onValueChange = { if (it.length <= 240) webBaseUrl = it },
                    label = { Text("Custom Chrome URL (optional)") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("web_session_url_input")
                )

                if (rooms.isNotEmpty()) {
                    Text(
                        text = "Link to room (optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedRoom == null,
                            onClick = {
                                selectedRoom = null
                                shareToRoom = false
                            },
                            label = { Text("All Chats") }
                        )
                        rooms.take(4).forEach { room ->
                            FilterChip(
                                selected = selectedRoom?.id == room.id,
                                onClick = { selectedRoom = room },
                                label = { Text(room.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }

                if (selectedRoom != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { shareToRoom = !shareToRoom }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = shareToRoom,
                                onCheckedChange = { shareToRoom = it }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Post Web session card in ${selectedRoom?.name}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        label.trim(),
                        selectedRoom,
                        shareToRoom && selectedRoom != null,
                        webBaseUrl.trim()
                    )
                },
                enabled = label.isNotBlank() && !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_start_web_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Start Web Session")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Cancel")
            }
        }
    )
}
