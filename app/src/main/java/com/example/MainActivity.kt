package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.core.AppContainer
import com.example.navigation.AftertapeNavHost
import com.example.ui.theme.AftertapeTheme

class MainActivity : ComponentActivity() {
    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#101110")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#101110")),
        )
        appContainer = AppContainer(applicationContext)
        setContent {
            AftertapeTheme {
                AftertapeNavHost(container = appContainer)
            }
        }
    }
}
