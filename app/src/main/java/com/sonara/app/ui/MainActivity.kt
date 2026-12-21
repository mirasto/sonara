package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.AppLanguage
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.sonara.app.data.Prefs

class MainActivity : FragmentActivity() {

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.localized(base))
    }

    private val authed = mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // When app lock is enabled, prevent screenshots and hide previews
        // in recent apps to protect archived messages.
        if (Prefs.get(this).appLock) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
            )
        }
        setContent {
            SonaraTheme {
                if (Prefs.get(this).appLock && !authed.value) {
                    LockScreen(onUnlock = { showPrompt() })
                } else {
                    MainScreen()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val locked = Prefs.get(this).appLock
        if (locked) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
            )
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        // Wait one minute before locking again to avoid prompting
        // after a brief visit to the system file or ringtone picker.
        if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 60_000) {
            authed.value = false
        }
        if (locked && !authed.value) showPrompt()
    }

    override fun onStop() {
        stoppedAt = System.currentTimeMillis()
        super.onStop()
    }

    private fun showPrompt() {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authed.value = true
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Sonara")
            .setSubtitle(appString(R.string.verify_your_identity))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.Lock, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 16.dp),
        )
        Text(appString(R.string.sonara_is_locked), style = MaterialTheme.typography.titleMedium)
        Button(onClick = onUnlock, modifier = Modifier.padding(top = 16.dp)) {
            Text(appString(R.string.unlock))
        }
    }
}

private data class Tab(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@androidx.compose.runtime.Composable
fun MainScreen() {
    val rules = LocalAppearance.current.rules
    val tabs = listOf(
        Tab(appString(R.string.notifications), Icons.Filled.Archive),
        Tab(appString(R.string.apps), Icons.Filled.Apps),
        Tab(appString(R.string.rules), Icons.Filled.Rule),
        Tab(appString(R.string.settings), Icons.Filled.Settings),
    )
    var selected by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                tabs.forEachIndexed { i, tab ->
                    if (i == 2 && !rules) return@forEachIndexed
                    NavigationBarItem(
                        modifier = Modifier.testTag("nav-$i"),
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.title, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                    )
                }
            }
        }
    ) { padding ->
        val modifier = Modifier.padding(padding)
        androidx.compose.animation.Crossfade(selected, animationSpec = androidx.compose.animation.core.tween(160), label = "tabs") { tab ->
        when (tab) {
            0 -> ArchiveScreen(modifier)
            1 -> AppsScreen(modifier)
            2 -> RulesScreen(modifier, onArchive = { selected = 0 })
            else -> SettingsScreen(modifier) { selected = 0 }
        }
        }
    }
}
