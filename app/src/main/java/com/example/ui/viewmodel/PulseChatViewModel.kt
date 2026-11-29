package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ChatMessage
import com.example.data.model.ChatRoom
import com.example.data.model.MessageKind
import com.example.data.model.RoomAccent
import com.example.data.model.UserProfile
import com.example.data.model.WebSession
import com.example.data.repository.PulseChatRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PulseChatViewModel(
    private val repository: PulseChatRepository,
    val currentUserId: String,
    val currentUserName: String,
    val currentUserEmail: String?,
    val currentUserPhotoUrl: String?
) : ViewModel() {

    private val _selectedRoomId = MutableStateFlow<String?>(null)
    val selectedRoomId: StateFlow<String?> = _selectedRoomId.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val userProfileState: StateFlow<UiState<UserProfile?>> =
        repository.observeUserProfile(currentUserId)
            .toUiState("Failed to load user profile")
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val roomsState: StateFlow<UiState<List<ChatRoom>>> =
        repository.observeRooms(currentUserId)
            .toUiState("Failed to load chat rooms")
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val webSessionsState: StateFlow<UiState<List<WebSession>>> =
        repository.observeWebSessions(currentUserId)
            .toUiState("Failed to load Web sessions")
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val activeRoomState: StateFlow<UiState<ChatRoom?>> =
        _selectedRoomId
            .flatMapLatest { roomId ->
                if (roomId.isNullOrBlank()) {
                    flowOf(UiState.Success(null))
                } else {
                    repository.observeRoom(roomId).toUiState("Failed to load room details")
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> =
        _selectedRoomId
            .flatMapLatest { roomId ->
                if (roomId.isNullOrBlank()) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(roomId, currentUserId)
                        .toUiState("Failed to load messages")
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    init {
        viewModelScope.launch {
            repository.syncUserProfile(
                displayName = currentUserName,
                email = currentUserEmail,
                photoUrl = currentUserPhotoUrl
            )
        }
    }

    fun selectRoom(roomId: String?) {
        _selectedRoomId.value = roomId
    }

    fun createRoom(
        name: String,
        topic: String,
        accent: RoomAccent,
        onCreated: (String) -> Unit
    ) {
        if (_isActionBusy.value) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val result = repository.createRoom(
                name = name,
                topic = topic,
                accent = accent,
                creatorName = currentUserName
            )
            _isActionBusy.value = false
            result.onSuccess { roomId ->
                _events.tryEmit("Pulse room created!")
                onCreated(roomId)
            }.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Could not create room")
            }
        }
    }

    fun joinRoomByCode(code: String, onJoined: (String) -> Unit) {
        if (_isActionBusy.value) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val result = repository.joinRoomByInviteCode(code, currentUserName)
            _isActionBusy.value = false
            result.onSuccess { roomId ->
                _events.tryEmit("Joined room!")
                onJoined(roomId)
            }.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Invalid invite code")
            }
        }
    }

    fun sendMessage(
        room: ChatRoom,
        text: String,
        kind: MessageKind = MessageKind.TEXT,
        webSessionUrl: String? = null
    ) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val result = repository.sendMessage(
                room = room,
                senderName = currentUserName,
                text = text,
                kind = kind,
                webSessionUrl = webSessionUrl
            )
            result.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to send message")
            }
        }
    }

    fun togglePinMessage(roomId: String, message: ChatMessage) {
        viewModelScope.launch {
            repository.togglePinMessage(roomId, message).onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to update pin")
            }
        }
    }

    fun reactToMessage(roomId: String, messageId: String) {
        viewModelScope.launch {
            repository.reactToMessage(roomId, messageId).onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to add reaction")
            }
        }
    }

    fun deleteMessage(roomId: String, messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(roomId, messageId).onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to delete message")
            }
        }
    }

    fun startNewWebSession(
        label: String,
        linkedRoom: ChatRoom? = null,
        shareToRoom: Boolean = false,
        customBaseUrl: String? = null,
        onStarted: (WebSession) -> Unit = {}
    ) {
        if (_isActionBusy.value) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val result = repository.startNewWebSession(
                label = label,
                roomId = linkedRoom?.id,
                roomName = linkedRoom?.name,
                customBaseUrl = customBaseUrl
            )
            _isActionBusy.value = false
            result.onSuccess { session ->
                if (shareToRoom && linkedRoom != null) {
                    repository.sendMessage(
                        room = linkedRoom,
                        senderName = currentUserName,
                        text = "Started a live Web Companion session (${session.label}) • Code: ${session.pairingCode}",
                        kind = MessageKind.WEB_LINK,
                        webSessionUrl = session.webUrl
                    )
                }
                _events.tryEmit("Web session ${session.pairingCode} started!")
                onStarted(session)
            }.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to start Web session")
            }
        }
    }

    fun toggleWebSessionStatus(session: WebSession) {
        viewModelScope.launch {
            repository.toggleWebSessionStatus(session).onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to update session")
            }
        }
    }

    fun deleteWebSession(sessionId: String) {
        viewModelScope.launch {
            repository.deleteWebSession(sessionId).onSuccess {
                _events.tryEmit("Web session revoked")
            }.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to revoke session")
            }
        }
    }

    fun updateStatusMessage(status: String) {
        viewModelScope.launch {
            repository.updateStatusMessage(status).onSuccess {
                _events.tryEmit("Status updated")
            }.onFailure { error ->
                _events.tryEmit(error.localizedMessage ?: "Failed to update status")
            }
        }
    }

    private fun <T> Flow<T>.toUiState(fallbackError: String): Flow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, fallbackError, rootError)
                emit(UiState.Error(rootError.localizedMessage ?: fallbackError))
            }

    private companion object {
        const val TAG = "PulseChatVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
