package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.AppLanguage
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    val hero = if (LocalDark.current) Color(0xFF16307F) else Color(0xFF0A1E5C)
    Surface(Modifier.fillMaxSize(), color = hero, contentColor = Color.White) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            SoundWave(Color.White, Modifier.width(96.dp).height(68.dp))
            Text(appString(R.string.sonara_is_locked), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(appString(R.string.verify_your_identity), style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center)
            Button(onClick = onUnlock, modifier = Modifier.padding(top = 8.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = hero)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(appString(R.string.unlock), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

private data class Tab(val id: String, val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private const val HOME = "home"
private const val NOTIFICATIONS = "notifications"
private const val CONTROL = "control"
private const val SETTINGS = "settings"

@androidx.compose.runtime.Composable
fun MainScreen() {
    val tabs = listOf(
        Tab(HOME, appString(R.string.home), Icons.Outlined.Home),
        Tab(NOTIFICATIONS, appString(R.string.notifications), Icons.Outlined.Notifications),
        Tab(CONTROL, appString(R.string.control), Icons.Outlined.Shield),
        Tab(SETTINGS, appString(R.string.settings), Icons.Outlined.Settings),
    )
    var selected by rememberSaveable { mutableStateOf(HOME) }
    var controlPart by rememberSaveable { mutableStateOf(CONTROL_APPS) }
    // One-time instructions for the screen being opened. A tap on the bar clears them.
    var archive by remember { mutableStateOf(ArchiveRequest()) }
    var openPermissions by remember { mutableStateOf(false) }
    var openGuide by remember { mutableStateOf(false) }
    // Tabs keep their filters. A request from another screen opens a fresh list.
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var archiveVisit by rememberSaveable { mutableStateOf(0) }
    fun open(tab: String, request: ArchiveRequest = ArchiveRequest(), permissions: Boolean = false, guide: Boolean = false) {
        archive = request
        if (request != ArchiveRequest()) archiveVisit++
        openPermissions = permissions
        openGuide = guide
        selected = tab
    }

    // Declared before the content, so windows and sections inside a tab handle Back first.
    androidx.activity.compose.BackHandler(selected != HOME) { open(HOME) }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        modifier = Modifier.testTag("nav-${tab.id}"),
                        selected = selected == tab.id,
                        onClick = { open(tab.id) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.title, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        ),
                    )
                }
            }
        }
    ) { padding ->
        val modifier = Modifier.padding(padding)
        androidx.compose.animation.Crossfade(selected, animationSpec = androidx.compose.animation.core.tween(160), label = "tabs") { tab ->
        when (tab) {
            HOME -> saved.SaveableStateProvider(HOME) { HomeScreen(modifier, onNotifications = { open(NOTIFICATIONS, it) },
                onPermissions = { open(SETTINGS, permissions = true) }, onGuide = { open(SETTINGS, guide = true) }) }
            NOTIFICATIONS -> saved.SaveableStateProvider("$NOTIFICATIONS-$archiveVisit") { ArchiveScreen(modifier, request = archive,
                onPermissions = { open(SETTINGS, permissions = true) }) }
            CONTROL -> saved.SaveableStateProvider(CONTROL) { ControlScreen(modifier, controlPart, { controlPart = it }, onArchive = { open(NOTIFICATIONS) }) }
            else -> SettingsScreen(modifier, openPermissions, openGuide, onCalls = {
                controlPart = CONTROL_CALLS
                open(CONTROL)
            }) { open(HOME) }
        }
        }
    }
}
