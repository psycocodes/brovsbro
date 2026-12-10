package com.brovsbro.app.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

/**
 * Email is the single identity (CLAUDE.md). The actual flow (magic link / OTP) is
 * backend-defined; this screen only collects the email for now.
 */
@Composable
fun SignInScreen(onSignedIn: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    val looksValid = email.contains('@') && email.substringAfter('@').contains('.')

    ScreenScaffold(title = "Bro vs Bro") { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Sign in with your email", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Same email everywhere: it's your identity across every game.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it.trim() },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = onSignedIn, enabled = looksValid, modifier = Modifier.fillMaxWidth()) {
                Text("Continue")
            }
            PlaceholderNote("no auth yet; backend decides magic link vs OTP")
        }
    }
}
