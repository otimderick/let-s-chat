package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.ChatMessage
import com.example.data.model.ChatRoom
import com.example.data.model.MessageKind
import com.example.data.model.RoomAccent
import com.example.data.model.UserProfile
import com.example.data.model.WebSession
import com.example.data.model.WebSessionStatus
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class PulseChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun <T> Flow<T>.logFirestoreErrors(
        operationType: OperationType,
        path: String,
        expectedUid: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun syncUserProfile(
        displayName: String,
        email: String?,
        photoUrl: String?
    ): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val safeName = displayName.trim().ifBlank { "Pulse Member" }.take(80)
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to email?.take(160),
                    "photoUrl" to photoUrl?.take(500),
                    "statusMessage" to "Ready to pulse",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any?>(
                    "displayName" to safeName,
                    "email" to email?.take(160),
                    "photoUrl" to photoUrl?.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user read." }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logFirestoreErrors(OperationType.GET, docRef.path, uid)
        )
    }

    suspend fun updateStatusMessage(statusMessage: String): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val trimmed = statusMessage.trim()
            require(trimmed.length <= 120) { "Status must be 120 characters or fewer." }
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "statusMessage" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeRooms(userId: String): Flow<List<ChatRoom>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user list." }
        val path = "rooms"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logFirestoreErrors(OperationType.LIST, path, uid)
        )
    }

    fun observeRoom(roomId: String): Flow<ChatRoom?> = flow {
        val uid = requireUserId()
        require(roomId.isNotBlank()) { "Room ID cannot be blank" }
        val docRef = db.collection("rooms").document(roomId)
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logFirestoreErrors(OperationType.GET, docRef.path, uid)
        )
    }

    suspend fun createRoom(
        name: String,
        topic: String,
        accent: RoomAccent,
        creatorName: String
    ): Result<String> {
        var docPath = "rooms"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim()
            val cleanTopic = topic.trim()
            val safeCreator = creatorName.trim().ifBlank { "Pulse Member" }.take(80)
            require(cleanName.length in 1..60) { "Room name must be between 1 and 60 characters." }
            require(cleanTopic.length <= 120) { "Topic must be 120 characters or fewer." }

            val inviteCode = generateCode(6)
            val roomRef = db.collection("rooms").document()
            val inviteRef = db.collection("room_invites").document(inviteCode)
            docPath = roomRef.path

            val roomPayload = mapOf(
                "ownerId" to uid,
                "name" to cleanName,
                "topic" to cleanTopic,
                "inviteCode" to inviteCode,
                "accentKey" to accent.key,
                "memberUids" to listOf(uid),
                "lastMessageText" to "Room created • Invite code: $inviteCode",
                "lastSenderName" to safeCreator,
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val invitePayload = mapOf(
                "roomId" to roomRef.id,
                "ownerId" to uid,
                "roomName" to cleanName,
                "createdAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                batch.set(roomRef, roomPayload)
                batch.set(inviteRef, invitePayload)
            }.await()

            Result.success(roomRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinRoomByInviteCode(rawCode: String, joinerName: String): Result<String> {
        var docPath = "room_invites"
        return try {
            val uid = requireUserId()
            val code = rawCode.trim().uppercase()
            require(code.length in 4..16 && code.matches(ID_REGEX)) {
                "Invite code must be 4–16 letters or digits."
            }
            val inviteRef = db.collection("room_invites").document(code)
            docPath = inviteRef.path
            val inviteSnap = inviteRef.get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("No PulseChat room found for code $code."))
            }
            val roomId = inviteSnap.getString("roomId")
                ?: return Result.failure(IllegalStateException("Invite record is missing a room ID."))

            val roomRef = db.collection("rooms").document(roomId)
            docPath = roomRef.path
            roomRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val updatedRoom = roomRef.get().await()
                .toObject(ChatRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            if (updatedRoom != null) {
                val safeJoiner = joinerName.trim().ifBlank { "Pulse Member" }.take(80)
                val msgRef = roomRef.collection("messages").document()
                val msgPayload = mapOf(
                    "senderId" to uid,
                    "senderName" to safeJoiner,
                    "text" to "$safeJoiner joined this PulseChat room.",
                    "kind" to MessageKind.SYSTEM.name,
                    "pinned" to false,
                    "reactionCount" to 0L,
                    "memberUids" to updatedRoom.memberUids,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                msgRef.set(msgPayload).await()
            }

            Result.success(roomId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeMessages(roomId: String, userId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user list." }
        require(roomId.isNotBlank()) { "Room ID cannot be blank" }
        val path = "rooms/$roomId/messages"
        emitAll(
            db.collection("rooms").document(roomId).collection("messages")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(Long.MAX_VALUE / 1000, 0) }
                }
                .logFirestoreErrors(OperationType.LIST, path, uid)
        )
    }

    suspend fun sendMessage(
        room: ChatRoom,
        senderName: String,
        text: String,
        kind: MessageKind = MessageKind.TEXT,
        webSessionUrl: String? = null
    ): Result<Unit> {
        var docPath = "rooms/${room.id}/messages"
        return try {
            val uid = requireUserId()
            require(room.id.isNotBlank()) { "Room ID cannot be blank." }
            val cleanText = text.trim()
            require(cleanText.length in 1..2000) { "Message must be between 1 and 2000 characters." }
            val safeSender = senderName.trim().ifBlank { "Pulse Member" }.take(80)

            val roomRef = db.collection("rooms").document(room.id)
            val msgRef = roomRef.collection("messages").document()
            docPath = msgRef.path

            val members = if (uid in room.memberUids) room.memberUids else (room.memberUids + uid).distinct()
            val messagePayload = mutableMapOf<String, Any?>(
                "senderId" to uid,
                "senderName" to safeSender,
                "text" to cleanText,
                "kind" to kind.name,
                "pinned" to false,
                "reactionCount" to 0L,
                "memberUids" to members,
                "webSessionUrl" to webSessionUrl?.take(300),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            val roomUpdates = mapOf(
                "lastMessageText" to cleanText.take(500),
                "lastSenderName" to safeSender,
                "messageCount" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                batch.set(msgRef, messagePayload)
                batch.update(roomRef, roomUpdates)
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePinMessage(roomId: String, message: ChatMessage): Result<Unit> {
        val docPath = "rooms/$roomId/messages/${message.id}"
        return try {
            requireUserId()
            require(roomId.isNotBlank() && message.id.isNotBlank()) { "Invalid room or message ID" }
            db.collection("rooms").document(roomId)
                .collection("messages").document(message.id)
                .update(
                    mapOf(
                        "pinned" to !message.pinned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun reactToMessage(roomId: String, messageId: String): Result<Unit> {
        val docPath = "rooms/$roomId/messages/$messageId"
        return try {
            requireUserId()
            require(roomId.isNotBlank() && messageId.isNotBlank()) { "Invalid room or message ID" }
            db.collection("rooms").document(roomId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "reactionCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(roomId: String, messageId: String): Result<Unit> {
        val docPath = "rooms/$roomId/messages/$messageId"
        return try {
            requireUserId()
            require(roomId.isNotBlank() && messageId.isNotBlank()) { "Invalid room or message ID" }
            db.collection("rooms").document(roomId)
                .collection("messages").document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeWebSessions(userId: String): Flow<List<WebSession>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed; refusing cross-user list." }
        val path = "users/$uid/web_sessions"
        emitAll(
            db.collection("users").document(uid).collection("web_sessions")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(WebSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .logFirestoreErrors(OperationType.LIST, path, uid)
        )
    }

    suspend fun startNewWebSession(
        label: String,
        roomId: String? = null,
        roomName: String? = null,
        customBaseUrl: String? = null
    ): Result<WebSession> {
        var docPath = "users/unauthenticated/web_sessions"
        return try {
            val uid = requireUserId()
            val cleanLabel = label.trim().ifBlank { "Web Browser" }.take(60)
            val pairingCode = "PLS-${generateCode(4)}"
            val cleanRoomId = roomId?.trim()?.takeIf { it.isNotBlank() && it.matches(ID_REGEX) }
            val cleanRoomName = roomName?.trim()?.takeIf { it.isNotBlank() }?.take(60)

            val rawBase = customBaseUrl?.trim()?.takeIf { it.isNotBlank() }
            val webUrl = if (rawBase != null) {
                val normalizedBase = if (rawBase.startsWith("http://") || rawBase.startsWith("https://")) {
                    rawBase
                } else {
                    "https://$rawBase"
                }.trimEnd('/').take(240)
                val separator = if ('?' in normalizedBase) "&" else "?"
                buildString {
                    append(normalizedBase)
                    append(separator).append("session=").append(pairingCode)
                    if (cleanRoomId != null) {
                        append("&room=").append(cleanRoomId)
                    }
                }.take(300)
            } else {
                "pulsechat://session/$pairingCode"
            }

            val sessionRef = db.collection("users").document(uid)
                .collection("web_sessions").document()
            docPath = sessionRef.path

            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "label" to cleanLabel,
                "pairingCode" to pairingCode,
                "webUrl" to webUrl,
                "status" to WebSessionStatus.ACTIVE.name,
                "roomId" to cleanRoomId,
                "roomName" to cleanRoomName,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            sessionRef.set(payload).await()
            val created = WebSession(
                id = sessionRef.id,
                userId = uid,
                label = cleanLabel,
                pairingCode = pairingCode,
                webUrl = webUrl,
                status = WebSessionStatus.ACTIVE.name,
                roomId = cleanRoomId,
                roomName = cleanRoomName,
                createdAt = Timestamp.now(),
                updatedAt = Timestamp.now()
            )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleWebSessionStatus(session: WebSession): Result<Unit> {
        var docPath = "users/unauthenticated/web_sessions/${session.id}"
        return try {
            val uid = requireUserId()
            require(session.id.isNotBlank()) { "Session ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("web_sessions").document(session.id)
            docPath = docRef.path
            val nextStatus = if (session.sessionStatus == WebSessionStatus.ACTIVE) {
                WebSessionStatus.PAUSED.name
            } else {
                WebSessionStatus.ACTIVE.name
            }
            docRef.update(
                mapOf(
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteWebSession(sessionId: String): Result<Unit> {
        var docPath = "users/unauthenticated/web_sessions/$sessionId"
        return try {
            val uid = requireUserId()
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("web_sessions").document(sessionId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun generateCode(length: Int): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    companion object {
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val RANDOM = SecureRandom()
        private val ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
        const val WEB_COMPANION_BASE_URL = "https://ais-pre-7twv5kdwz7urltionphvtr-841136471709.europe-west2.run.app"
    }
}
