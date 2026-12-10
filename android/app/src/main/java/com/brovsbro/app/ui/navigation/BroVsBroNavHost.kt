package com.brovsbro.app.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.brovsbro.app.feature.auth.SignInScreen
import com.brovsbro.app.feature.chat.ChatScreen
import com.brovsbro.app.feature.game.GameScreen
import com.brovsbro.app.feature.groups.GroupsScreen
import com.brovsbro.app.feature.leaderboard.LeaderboardScreen
import com.brovsbro.app.feature.today.TodayScreen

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
            startDestination = Routes.SIGN_IN,
            modifier = Modifier.padding(padding),
        ) {
            composable(Routes.SIGN_IN) {
                SignInScreen(onSignedIn = {
                    navController.navigate(Routes.TODAY) {
                        popUpTo(Routes.SIGN_IN) { inclusive = true }
                    }
                })
            }
            composable(Routes.TODAY) {
                TodayScreen(
                    onOpenGame = { navController.navigate(Routes.game(it)) },
                    onOpenChat = { navController.navigate(Routes.chat(it)) },
                )
            }
            composable(Routes.GROUPS) { GroupsScreen() }
            composable(Routes.LEADERBOARD) { LeaderboardScreen() }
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
                ChatScreen(gameId = gameId, onBack = { navController.popBackStack() })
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
