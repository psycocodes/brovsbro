package com.brovsbro.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.feature.submit.HandleIncomingResults
import com.brovsbro.app.feature.submit.openSubmitResult
import com.brovsbro.app.feature.submit.submitResultDestination
import com.brovsbro.app.feature.auth.SignInScreen
import com.brovsbro.app.feature.chat.ChatScreen
import com.brovsbro.app.feature.game.GameScreen
import com.brovsbro.app.feature.groups.CreateGroupScreen
import com.brovsbro.app.feature.groups.GroupDetailScreen
import com.brovsbro.app.feature.groups.GroupsScreen
import com.brovsbro.app.feature.groups.HandleIncomingInvites
import com.brovsbro.app.feature.groups.JoinGroupScreen
import com.brovsbro.app.feature.leaderboard.LeaderboardScreen
import com.brovsbro.app.feature.profile.ProfileScreen
import com.brovsbro.app.feature.today.TodayScreen
import com.brovsbro.app.ui.appContainer

private data class TopLevelTab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    TopLevelTab(Routes.TODAY, "Today", Icons.Filled.Home),
    TopLevelTab(Routes.GROUPS, "Groups", Icons.Filled.Person),
    TopLevelTab(Routes.LEADERBOARD, "Leaderboard", Icons.Filled.Star),
)

@Composable
fun BroVsBroNavHost(navController: NavHostController = rememberNavController()) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val auth = appContainer().authRepository
    val restored by auth.sessionRestored.collectAsStateWithLifecycle()
    val session by auth.session.collectAsStateWithLifecycle()

    // The splash screen (MainActivity) already stays up until the persisted session is read. This
    // guard remains because the first composition can run before that: the start destination below is
    // picked once, so it must not be chosen from a not-yet-restored (signed-out) session.
    if (!restored) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    val signedIn = session != null
    val startDestination = remember { if (signedIn) Routes.TODAY else Routes.SIGN_IN }

    // The session drives navigation: signing in lands on Today; signing out (or a revoked
    // session) clears the whole back stack down to Sign-in.
    LaunchedEffect(signedIn) {
        val route = navController.currentBackStackEntry?.destination?.route
        if (signedIn && route == Routes.SIGN_IN) {
            navController.navigate(Routes.TODAY) { popUpTo(Routes.SIGN_IN) { inclusive = true } }
        } else if (!signedIn && route != null && route != Routes.SIGN_IN) {
            navController.navigate(Routes.SIGN_IN) { popUpTo(navController.graph.id) { inclusive = true } }
        }
    }
    // Shared results wait in the inbox until there is a signed-in user to submit them.
    if (signedIn) {
        HandleIncomingResults(navController)
        // Same for invite links (brovsbro://join/CODE): open Join with the code prefilled.
        HandleIncomingInvites(navController)
    }

    Scaffold(
        // Screens draw their own top bar (ScreenScaffold), which handles the status bar inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (currentRoute in Routes.topLevel) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { navController.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.SIGN_IN) { SignInScreen() }
            composable(Routes.TODAY) {
                TodayScreen(
                    onOpenGame = { navController.navigate(Routes.game(it)) },
                    onOpenChat = { navController.navigate(Routes.chat(it)) },
                    onOpenProfile = { navController.navigate(Routes.PROFILE) },
                    onPasteResult = { navController.openSubmitResult(it, CaptureSource.PASTE) },
                )
            }
            composable(Routes.PROFILE) { ProfileScreen(onBack = { navController.popBackStack() }) }
            submitResultDestination(navController)
            composable(Routes.GROUPS) {
                GroupsScreen(
                    onOpenGroup = { navController.navigate(Routes.groupDetail(it)) },
                    onCreateGroup = { navController.navigate(Routes.GROUP_CREATE) },
                    onJoinGroup = { navController.navigate(Routes.groupJoin()) },
                )
            }
            composable(Routes.GROUP_CREATE) {
                CreateGroupScreen(
                    onBack = { navController.popBackStack() },
                    onCreated = { id ->
                        navController.navigate(Routes.groupDetail(id)) {
                            popUpTo(Routes.GROUP_CREATE) { inclusive = true }
                        }
                    },
                )
            }
            composable(
                Routes.GROUP_JOIN,
                arguments = listOf(navArgument(Routes.ARG_INVITE_CODE) { type = NavType.StringType; defaultValue = "" }),
            ) { entry ->
                JoinGroupScreen(
                    initialCode = entry.arguments?.getString(Routes.ARG_INVITE_CODE).orEmpty(),
                    onBack = { navController.popBackStack() },
                    onJoined = { id ->
                        navController.navigate(Routes.groupDetail(id)) {
                            popUpTo(Routes.GROUP_JOIN) { inclusive = true }
                        }
                    },
                )
            }
            composable(
                Routes.GROUP_DETAIL,
                arguments = listOf(navArgument(Routes.ARG_GROUP_ID) { type = NavType.StringType }),
            ) { entry ->
                val groupId = requireNotNull(entry.arguments?.getString(Routes.ARG_GROUP_ID))
                GroupDetailScreen(groupId = groupId, onBack = { navController.popBackStack() })
            }
            composable(Routes.LEADERBOARD) {
                LeaderboardScreen(onOpenGroups = { navController.navigateToTab(Routes.GROUPS) })
            }
            composable(
                Routes.GAME,
                arguments = listOf(navArgument(Routes.ARG_GAME_ID) { type = NavType.StringType }),
            ) { entry ->
                val gameId = requireNotNull(entry.arguments?.getString(Routes.ARG_GAME_ID))
                GameScreen(
                    gameId = gameId,
                    onBack = { navController.popBackStack() },
                    onOpenChat = { navController.navigate(Routes.chat(gameId)) },
                )
            }
            composable(
                Routes.CHAT,
                arguments = listOf(navArgument(Routes.ARG_GAME_ID) { type = NavType.StringType }),
            ) { entry ->
                val gameId = requireNotNull(entry.arguments?.getString(Routes.ARG_GAME_ID))
                ChatScreen(
                    gameId = gameId,
                    onBack = { navController.popBackStack() },
                    // Swap chat for the game so Back from the game returns to where chat was opened.
                    onPlayNow = {
                        navController.navigate(Routes.game(gameId)) {
                            popUpTo(Routes.CHAT) { inclusive = true }
                        }
                    },
                )
            }
        }
    }
}

// Sign-in (the graph's start destination) is popped after login, so tabs pop up to Today,
// which is the root of the back stack from then on.
private fun NavHostController.navigateToTab(route: String) = navigate(route) {
    popUpTo(Routes.TODAY) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
