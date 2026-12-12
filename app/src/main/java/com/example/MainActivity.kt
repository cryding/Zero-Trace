package com.example

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.ZeroTraceTheme
import com.zerotrace.di.ZeroTraceContainer
import com.zerotrace.presentation.ZeroTraceViewModel
import com.zerotrace.presentation.navigation.ZeroTraceApp

class MainActivity : ComponentActivity() {

    private var deepLinkInvite by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        extractInviteLink(intent)

        val container = ZeroTraceContainer.getInstance(applicationContext)

        setContent {
            ZeroTraceTheme {
                val vm: ZeroTraceViewModel = viewModel(
                    factory = ZeroTraceViewModel.Factory(container.repository, container.engine)
                )
                val settings by vm.privacySettings.collectAsStateWithLifecycle()

                LaunchedEffect(settings.screenshotProtectionEnabled) {
                    if (settings.screenshotProtectionEnabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }

                ZeroTraceApp(
                    viewModel = vm,
                    pendingDeepLinkInvite = deepLinkInvite,
                    onDeepLinkConsumed = { deepLinkInvite = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractInviteLink(intent)
    }

    private fun extractInviteLink(intent: Intent?) {
        val data = intent?.dataString
        if (!data.isNullOrBlank() && data.startsWith("zerotrace://invite?")) {
            deepLinkInvite = data
        }
    }
}
