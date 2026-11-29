package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class WebSessionStatus {
    ACTIVE,
    PAUSED;

    companion object {
        fun fromRaw(raw: String?): WebSessionStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class MessageKind {
    TEXT,
    WEB_LINK,
    SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageKind =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class RoomAccent(val key: String, val label: String) {
    CYAN("cyan", "Electric Mint"),
    INDIGO("indigo", "Signal Indigo"),
    CORAL("coral", "Pulse Coral"),
    AMBER("amber", "Solar Amber");

    companion object {
        fun fromKey(key: String?): RoomAccent =
            entries.firstOrNull { it.key == key } ?: CYAN
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val statusMessage: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WebSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val label: String = "",
    val pairingCode: String = "",
    val webUrl: String = "",
    val status: String = WebSessionStatus.ACTIVE.name,
    val roomId: String? = null,
    val roomName: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val sessionStatus: WebSessionStatus
        get() = WebSessionStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class ChatRoom(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val topic: String = "",
    val inviteCode: String = "",
    val accentKey: String = RoomAccent.CYAN.key,
    val memberUids: List<String> = emptyList(),
    val lastMessageText: String = "",
    val lastSenderName: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val accent: RoomAccent
        get() = RoomAccent.fromKey(accentKey)
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val kind: String = MessageKind.TEXT.name,
    val pinned: Boolean = false,
    val reactionCount: Long = 0L,
    val memberUids: List<String> = emptyList(),
    val webSessionUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val messageKind: MessageKind
        get() = MessageKind.fromRaw(kind)
}
