package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.signOut
import com.example.data.model.ChatRoom
import com.example.data.repository.PulseChatRepository
import com.example.ui.components.CreateRoomDialog
import com.example.ui.components.JoinRoomDialog
import com.example.ui.components.StartNewWebDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatRoomScreen
import com.example.ui.screens.ChatsScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.WebSessionsScreen
import com.example.ui.theme.PulseChatTheme
import com.example.ui.viewmodel.PulseChatViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private const val ROUTE_CHATS = "chats"
private const val ROUTE_WEB_SESSIONS = "web_sessions"
private const val ROUTE_PROFILE = "profile"
private const val ROUTE_CHAT_ROOM = "chat_room/{roomId}"

private fun chatRoomRoute(roomId: String) = "chat_room/$roomId"

private data class TopDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TOP_DESTINATIONS = listOf(
    TopDestination(
        route = ROUTE_CHATS,
        labelRes = R.string.nav_chats,
        selectedIcon = Icons.Rounded.Forum,
        unselectedIcon = Icons.Outlined.Forum,
        testTag = "nav_chats_tab"
    ),
    TopDestination(
        route = ROUTE_WEB_SESSIONS,
        labelRes = R.string.nav_web_sync,
        selectedIcon = Icons.Rounded.Language,
        unselectedIcon = Icons.Outlined.Language,
        testTag = "nav_web_tab"
    ),
    TopDestination(
        route = ROUTE_PROFILE,
        labelRes = R.string.nav_profile,
        selectedIcon = Icons.Rounded.Person,
        unselectedIcon = Icons.Outlined.Person,
        testTag = "nav_profile_tab"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var darkThemeEnabled by rememberSaveable { mutableStateOf(true) }
            PulseChatTheme(darkTheme = darkThemeEnabled) {
                AppContent(
                    darkThemeEnabled = darkThemeEnabled,
                    onToggleDarkTheme = { darkThemeEnabled = it }
                )
            }
        }
    }
}

@Composable
fun AppContent(
    darkThemeEnabled: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            PulseChatShell(
                user = user,
                darkThemeEnabled = darkThemeEnabled,
                onToggleDarkTheme = onToggleDarkTheme
            )
        }
    }
}

@Composable
private fun PulseChatShell(
    user: FirebaseUser,
    darkThemeEnabled: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PulseChatViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repo = PulseChatRepository(db)
                PulseChatViewModel(
                    repository = repo,
                    currentUserId = user.uid,
                    currentUserName = user.displayName ?: "Pulse Member",
                    currentUserEmail = user.email,
                    currentUserPhotoUrl = user.photoUrl?.toString()
                )
            }
        }
    )

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val userProfileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val roomsState by viewModel.roomsState.collectAsStateWithLifecycle()
    val webSessionsState by viewModel.webSessionsState.collectAsStateWithLifecycle()
    val activeRoomState by viewModel.activeRoomState.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val isActionBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    var showCreateRoomDialog by remember { mutableStateOf(false) }
    var showJoinRoomDialog by remember { mutableStateOf(false) }
    var startWebPreselectedRoom by remember { mutableStateOf<ChatRoom?>(null) }
    var showStartWebDialog by remember { mutableStateOf(false) }

    val showChrome = currentRoute in setOf(ROUTE_CHATS, ROUTE_WEB_SESSIONS, ROUTE_PROFILE)
    val allRooms = (roomsState as? UiState.Success)?.data.orEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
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
                if (showChrome && useRail) {
                    NavigationRail {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_CHATS
                    ) {
                        composable(ROUTE_CHATS) {
                            LaunchedEffect(Unit) { viewModel.selectRoom(null) }
                            ChatsScreen(
                                roomsState = roomsState,
                                webSessionsState = webSessionsState,
                                onOpenRoom = { roomId ->
                                    viewModel.selectRoom(roomId)
                                    navController.navigate(chatRoomRoute(roomId))
                                },
                                onOpenCreateRoom = { showCreateRoomDialog = true },
                                onOpenJoinRoom = { showJoinRoomDialog = true },
                                onOpenStartNewWeb = {
                                    startWebPreselectedRoom = null
                                    showStartWebDialog = true
                                },
                                onOpenWebSyncTab = {
                                    navController.navigate(ROUTE_WEB_SESSIONS) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            )
                        }

                        composable(ROUTE_WEB_SESSIONS) {
                            LaunchedEffect(Unit) { viewModel.selectRoom(null) }
                            WebSessionsScreen(
                                webSessionsState = webSessionsState,
                                onStartNewWeb = {
                                    startWebPreselectedRoom = null
                                    showStartWebDialog = true
                                },
                                onToggleStatus = { viewModel.toggleWebSessionStatus(it) },
                                onDeleteSession = { viewModel.deleteWebSession(it) },
                                onShowFeedback = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }

                        composable(ROUTE_PROFILE) {
                            LaunchedEffect(Unit) { viewModel.selectRoom(null) }
                            ProfileScreen(
                                displayName = user.displayName ?: "Pulse Member",
                                email = user.email,
                                photoUrl = user.photoUrl?.toString(),
                                userProfileState = userProfileState,
                                roomsState = roomsState,
                                webSessionsState = webSessionsState,
                                darkThemeEnabled = darkThemeEnabled,
                                onToggleDarkTheme = onToggleDarkTheme,
                                onSaveStatus = { viewModel.updateStatusMessage(it) },
                                onSignOut = {
                                    viewModel.selectRoom(null)
                                    signOut(credentialManager, scope)
                                }
                            )
                        }

                        composable(
                            route = ROUTE_CHAT_ROOM,
                            arguments = listOf(navArgument("roomId") { type = NavType.StringType })
                        ) { entry ->
                            val roomId = entry.arguments?.getString("roomId").orEmpty()
                            LaunchedEffect(roomId) {
                                viewModel.selectRoom(roomId)
                            }
                            ChatRoomScreen(
                                roomState = activeRoomState,
                                messagesState = activeMessagesState,
                                currentUserId = user.uid,
                                onBack = {
                                    viewModel.selectRoom(null)
                                    navController.popBackStack()
                                },
                                onSendMessage = { room, text ->
                                    viewModel.sendMessage(room, text)
                                },
                                onStartWebForRoom = { room ->
                                    startWebPreselectedRoom = room
                                    showStartWebDialog = true
                                },
                                onReactMessage = { rId, mId ->
                                    viewModel.reactToMessage(rId, mId)
                                },
                                onTogglePinMessage = { rId, msg ->
                                    viewModel.togglePinMessage(rId, msg)
                                },
                                onDeleteMessage = { rId, mId ->
                                    viewModel.deleteMessage(rId, mId)
                                },
                                onShowFeedback = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateRoomDialog) {
        CreateRoomDialog(
            isBusy = isActionBusy,
            onDismiss = { showCreateRoomDialog = false },
            onCreate = { name, topic, accent ->
                viewModel.createRoom(name, topic, accent) { roomId ->
                    showCreateRoomDialog = false
                    viewModel.selectRoom(roomId)
                    navController.navigate(chatRoomRoute(roomId))
                }
            }
        )
    }

    if (showJoinRoomDialog) {
        JoinRoomDialog(
            isBusy = isActionBusy,
            onDismiss = { showJoinRoomDialog = false },
            onJoin = { code ->
                viewModel.joinRoomByCode(code) { roomId ->
                    showJoinRoomDialog = false
                    viewModel.selectRoom(roomId)
                    navController.navigate(chatRoomRoute(roomId))
                }
            }
        )
    }

    if (showStartWebDialog) {
        StartNewWebDialog(
            rooms = allRooms,
            preselectedRoom = startWebPreselectedRoom,
            isBusy = isActionBusy,
            onDismiss = { showStartWebDialog = false },
            onConfirm = { label, linkedRoom, shareToRoom, customBaseUrl ->
                viewModel.startNewWebSession(
                    label = label,
                    linkedRoom = linkedRoom,
                    shareToRoom = shareToRoom,
                    customBaseUrl = customBaseUrl
                ) {
                    showStartWebDialog = false
                    if (currentRoute == ROUTE_CHATS) {
                        navController.navigate(ROUTE_WEB_SESSIONS) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            }
        )
    }
}
