package com.chikika.ultrasend

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chikika.ultrasend.data.IncomingNotifier
import com.chikika.ultrasend.ui.UltraSendRoot
import com.chikika.ultrasend.ui.theme.UltraSendTheme

class MainActivity : ComponentActivity() {
    private var pendingFullScreenIncoming = false

    private val requestLocalNetwork = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        UltraSendApp.container(this).onLocalNetworkPermissionResult(granted)
        // Android drops a second request made in the same frame; chain the
        // notification prompt after this callback instead.
        requestNotificationsIfNeeded()
    }

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* notifications are optional; nothing to resume on the result */ }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyFullScreenIncoming(intent)
        val container = UltraSendApp.container(this)
        val settings = container.settings
        // The app theme can be forced independently of the system, so resolve
        // the bar icon tint from the setting instead of the system night mode.
        val dark = when (settings.themeMode.value) {
            "light" -> false
            "dark" -> true
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)

        // Android 17 (API 37) blocks all LAN sockets for apps targeting 37+
        // until this runtime permission is granted. The listener was deferred
        // in Application.onCreate; the callback completes it. Sharing the
        // check with AppContainer keeps the gate in sync when the platform
        // does not even declare the permission (older ROMs).
        if (container.needsLocalNetworkPermission()) {
            requestLocalNetwork.launch(AppContainer.LOCAL_NETWORK_PERMISSION)
        } else {
            container.onLocalNetworkPermissionResult(true)
            requestNotificationsIfNeeded()
        }
        if (savedInstanceState == null) handleSharedIntent(intent)

        setContent {
            val oled by settings.oled.collectAsStateWithLifecycle()
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            LaunchedEffect(darkTheme) {
                // Keep the bar icons in sync when the user switches theme mode
                // without recreating the activity.
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            UltraSendTheme(darkTheme = darkTheme, oled = oled) {
                UltraSendRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyFullScreenIncoming(intent)
        handleSharedIntent(intent)
    }

    /**
     * The foreground service exists only to keep the listener alive when the
     * UI is not visible. While the app is resumed it would just add a redundant
     * notification, so stop it here and restart it on [onStop].
     */
    override fun onResume() {
        super.onResume()
        if (!pendingFullScreenIncoming && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        }
        pendingFullScreenIncoming = false
        stopService(Intent(this, com.chikika.ultrasend.service.UltraSendService::class.java))
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing && !isChangingConfigurations && UltraSendApp.container(this).settings.serviceEnabled.value) {
            startForegroundService(Intent(this, com.chikika.ultrasend.service.UltraSendService::class.java))
        }
    }

    /** Let an incoming-transfer full-screen intent show over the lock screen. */
    private fun applyFullScreenIncoming(intent: Intent?) {
        if (intent?.getBooleanExtra(IncomingNotifier.EXTRA_FULL_SCREEN_INCOMING, false) != true) return
        pendingFullScreenIncoming = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    private fun handleSharedIntent(intent: Intent?) {
        if (intent == null) return
        val uris = extractSharedUris(intent)
        if (uris.isNotEmpty()) {
            UltraSendApp.container(this).offerSharedUris(uris)
            return
        }
        // LocalSend also accepts plain text shared from other apps: one
        // ACTION_SEND with EXTRA_TEXT rather than EXTRA_STREAM.
        if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let {
                UltraSendApp.container(this).offerSharedText(it)
            }
        }
    }

    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(streamExtra(intent))
            Intent.ACTION_SEND_MULTIPLE -> streamListExtra(intent)
            else -> emptyList()
        }
    }

    private fun streamExtra(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun streamListExtra(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}
