package io.github.imkamaran.appguard.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.imkamaran.appguard.AppGuardApp
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import android.content.Intent
import io.github.imkamaran.appguard.policy.PolicySchema
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.imkamaran.appguard.policy.AppPolicy
import io.github.imkamaran.appguard.policy.Category
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

class MainActivity : ComponentActivity() {
    /** Package whose policy editor a notification asked to open; consumed by [AppGuardRoot]. */
    private val pendingPackage = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pendingPackage.value = intent?.getStringExtra(EXTRA_PACKAGE)
        val policies = (application as AppGuardApp).policies
        setContent {
            val config by policies.state.collectAsStateWithLifecycle()
            val dark = isAppInDarkTheme(config.ui)
            // System-bar icons follow the app's theme choice, not only the system setting.
            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            AppGuardTheme(config.ui) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppGuardRoot(pendingPackage.value) { pendingPackage.value = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PACKAGE)?.let { pendingPackage.value = it }
    }

    companion object {
        const val EXTRA_PACKAGE = "io.github.imkamaran.appguard.extra.PACKAGE"
    }
}

sealed interface Screen {
    data object Home : Screen
    data class Apps(val protectedOnly: Boolean = false, val category: Category? = null) : Screen
    data class Audit(val weekly: Boolean = false) : Screen
    data object Settings : Screen
    class Policy(val packageName: String) : Screen {
        var draft by mutableStateOf<AppPolicy?>(null)
    }
}

class NavigationState : ViewModel() {
    val stack = mutableStateListOf<Screen>(Screen.Home)
}

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Outlined.Home),
    Tab(Screen.Apps(), "Apps", Icons.AutoMirrored.Outlined.List),
    Tab(Screen.Audit(), "Audit log", Icons.Outlined.Notifications),
    Tab(Screen.Settings, "Settings", Icons.Outlined.Settings),
)

@Composable
fun AppGuardRoot(openPackage: String? = null, onOpened: () -> Unit = {}) {
    val stack = viewModel<NavigationState>().stack
    val pages = rememberSaveableStateHolder()
    val current = stack.last()
    fun open(s: Screen) {
        if (s is Screen.Policy) {
            stack.add(s)
        } else {
            if (s is Screen.Apps && (s.protectedOnly || s.category != null) && s != current) {
                pages.removeState("apps-${s.protectedOnly}-${s.category}")
            }
            stack.clear()
            stack.add(s)
        }
    }
    LaunchedEffect(openPackage) {
        if (openPackage != null && PolicySchema.isValidPackageName(openPackage)) {
            if ((stack.lastOrNull() as? Screen.Policy)?.packageName != openPackage) open(Screen.Policy(openPackage))
            onOpened()
        }
    }
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    if (current is Screen.Policy) {
        androidx.compose.runtime.key(current) {
            PolicyEditorScreen(current, onBack = { stack.removeAt(stack.lastIndex) })
        }
        return
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                for (t in tabs) {
                    NavigationBarItem(
                        selected = current::class == t.screen::class,
                        onClick = { open(t.screen) },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        Crossfade(current, label = "Tab change") { page ->
            when (page) {
                Screen.Home -> HomeScreen(m, onOpenApp = { open(Screen.Policy(it)) }, onOpenTab = ::open)
                is Screen.Apps -> pages.SaveableStateProvider("apps-${page.protectedOnly}-${page.category}") {
                    AppListScreen(m, page, onOpenApp = { open(Screen.Policy(it)) })
                }
                is Screen.Audit -> AuditScreen(m, page.weekly)
                Screen.Settings -> SettingsScreen(m)
                is Screen.Policy -> Unit
            }
        }
    }
}
