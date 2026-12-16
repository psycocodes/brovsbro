package com.brovsbro.app.feature.groups

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.navigation.Routes

/** Opens the Join screen, code prefilled, for invite links that reached the app (see `MainActivity`). */
@Composable
fun HandleIncomingInvites(navController: NavHostController) {
    val inbox = appContainer().incomingInvites
    LaunchedEffect(inbox, navController) {
        inbox.events.collect { code -> navController.navigate(Routes.groupJoin(code)) }
    }
}
