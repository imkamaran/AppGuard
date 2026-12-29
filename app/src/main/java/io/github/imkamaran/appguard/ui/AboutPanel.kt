package io.github.imkamaran.appguard.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.TextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import io.github.imkamaran.appguard.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.imkamaran.appguard.BuildConfig
import io.github.imkamaran.appguard.policy.PolicySchema

private const val GITHUB_HANDLE = "imkamaran"
private const val GITHUB_URL = "https://github.com/$GITHUB_HANDLE"
private const val REPOSITORY = "$GITHUB_URL/AppGuard"

@Composable
fun AboutScreen(modifier: Modifier, onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    fun browse(url: String) {
        runCatching { uri.openUri(url) }.onFailure {
            Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
        }
    }
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to settings") }
            Text("About", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = cs.primary, contentColor = cs.onPrimary),
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_notification), null, Modifier.size(64.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("AppGuard", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge)
                }
            }
            SectionCard("How AppGuard works", icon = AppIcons.Shield) {
                Text(
                    "Choose what each app can access on a rooted Android device. You can limit access to your location, identifiers, contacts, camera, microphone and more.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "To apply a policy, enable it here and add the app to AppGuard’s scope in LSPosed or Vector.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SectionCard("Your data", icon = AppIcons.VerifiedUser) {
                Text("AppGuard stores policies and audit logs on this device. It has no network access, accounts or telemetry.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            SettingsGroup("Changelog", icon = AppIcons.Code) {
                Text("0.6.0", style = MaterialTheme.typography.titleSmall)
                Bullet("Requires a framework with libxposed API 102 or newer.")
                Bullet("Added controls for media, installed apps, advertising IDs, locale and time zone.")
                Bullet("Review policy changes before saving or discarding them.")
                Bullet("Open filtered activity from Home and sort apps by protection or recent access.")
                Bullet("Browse the audit log by day and open event details in a sheet.")
                Spacer(Modifier.height(10.dp))
                Text("0.5.1", style = MaterialTheme.typography.titleSmall)
                Bullet("Added carrier country and network code controls for service state and serving cell data.")
                TextButton(onClick = { browse("$REPOSITORY/releases") }) { Text("All releases") }
            }
            SettingsGroup("Open-source licenses", icon = AppIcons.OpenInNew) {
                Text("AppGuard is licensed under the GNU General Public License, version 3 or later.")
                TextButton(onClick = { browse("https://www.gnu.org/licenses/gpl-3.0.html") }) { Text("GNU GPL v3") }
                Text("AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines, kotlinx.serialization and libxposed use the Apache License 2.0.")
                TextButton(onClick = { browse("https://www.apache.org/licenses/LICENSE-2.0") }) { Text("Apache License 2.0") }
            }
            SectionCard("App details") {
                KeyValue("Build", BuildConfig.VERSION_CODE.toString())
                KeyValue("Policy schema", "v${PolicySchema.SCHEMA_VERSION}")
                KeyValue("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                TextButton(onClick = {
                    val diagnostics = listOf(
                        "AppGuard ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        "Schema v${PolicySchema.SCHEMA_VERSION}",
                        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                        "Device ${Build.MANUFACTURER} ${Build.MODEL}",
                        "ABI ${Build.SUPPORTED_ABIS.joinToString()}",
                    ).joinToString("\n")
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("AppGuard diagnostics", diagnostics))
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Diagnostics copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy diagnostics") }
                AboutLink(AppIcons.Code, "Source code", "AppGuard on GitHub") { browse(REPOSITORY) }
                Spacer(Modifier.height(8.dp))
                AboutLink(
                    icon = AppIcons.Code,
                    label = "Developer",
                    value = "@$GITHUB_HANDLE on GitHub",
                    onClick = { browse(GITHUB_URL) },
                )
            }
        }
    }
}

@Composable
private fun AboutLink(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerHighest)
            .clickable(onClickLabel = "Open $value", onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, cs.primaryContainer, cs.onPrimaryContainer)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        Icon(AppIcons.OpenInNew, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}
