package com.brovsbro.app.feature.submit

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.navigation.Routes

/** Kept out of `BroVsBroNavHost` so the shared nav host only needs a call to each of these. */
fun NavGraphBuilder.submitResultDestination(navController: NavHostController) {
    composable(
        Routes.SUBMIT_RESULT,
        arguments = listOf(
            navArgument(Routes.ARG_SOURCE) { type = NavType.StringType; defaultValue = CaptureSource.PASTE.name },
            navArgument(Routes.ARG_TEXT) { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val source = entry.arguments?.getString(Routes.ARG_SOURCE)
            ?.let { name -> CaptureSource.entries.firstOrNull { it.name == name } }
            ?: CaptureSource.PASTE
        val text = entry.arguments?.getString(Routes.ARG_TEXT).orEmpty()
        SubmitResultScreen(
            text = text,
            source = source,
            onBack = { navController.popBackStack() },
            onOpenChat = { gameId ->
                navController.navigate(Routes.chat(gameId)) {
                    popUpTo(Routes.SUBMIT_RESULT) { inclusive = true }
                }
            },
            onDone = { navController.popBackStack() },
        )
    }
}

/** Opens the submit screen for result text shared into the app (see `MainActivity`). */
@Composable
fun HandleIncomingResults(navController: NavHostController) {
    val inbox = appContainer().incomingResults
    LaunchedEffect(inbox, navController) {
        inbox.events.collect { navController.openSubmitResult(it.text, it.source) }
    }
}

fun NavHostController.openSubmitResult(text: String, source: CaptureSource) {
    navigate(Routes.submitResult(Uri.encode(text), source))
}
