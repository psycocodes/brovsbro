package com.brovsbro.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.brovsbro.app.BroVsBroApp
import com.brovsbro.app.di.AppContainer

/** Access the app-wide [AppContainer] from a composable. */
@Composable
fun appContainer(): AppContainer =
    (LocalContext.current.applicationContext as BroVsBroApp).container
