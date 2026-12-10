package com.brovsbro.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.brovsbro.app.ui.navigation.BroVsBroNavHost
import com.brovsbro.app.ui.theme.BroVsBroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BroVsBroTheme {
                BroVsBroNavHost()
            }
        }
    }
}
