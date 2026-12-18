package com.cliproxy.monitor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.cliproxy.monitor.ui.CLIProxyMonitorApp
import com.cliproxy.monitor.ui.theme.CLIProxyMonitorTheme

/**
 * Main launcher activity hosting the CLIProxy Monitor Compose shell.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as CLIProxyMonitorApplication).appContainer
        setContent {
            CLIProxyMonitorTheme {
                CLIProxyMonitorApp(
                    shellController = appContainer.shellController,
                    connectionController = appContainer.connectionController,
                    dashboardController = appContainer.dashboardController,
                )
            }
        }
    }
}
