package io.github.imkamaran.appguard.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.imkamaran.appguard.ModuleStatus
import io.github.imkamaran.appguard.R
import io.github.imkamaran.appguard.audit.AuditFilter
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.AuditEvent
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.PolicySummary
import io.github.imkamaran.appguard.policy.ReportMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val REPORT_DAYS = 7

@Composable
fun HomeScreen(modifier: Modifier, onOpenApp: (String) -> Unit, onOpenTab: (Screen) -> Unit) {
    val app = appGuard()
    val config by app.policies.state.collectAsStateWithLifecycle()
    val publish by app.policies.publishStatus.collectAsStateWithLifecycle()
    val module by ModuleStatus.state.collectAsStateWithLifecycle()
    val auditVersion by app.audit.version.collectAsStateWithLifecycle()
    val tz = remember { TimeZone.getDefault() }
    val recent by produceState(emptyList<AuditEvent>(), auditVersion) {
        value = withContext(Dispatchers.IO) {
            app.audit.query(
                AuditFilter(
                    categories = Category.entries.toSet() - Category.SYSTEM,
                    actions = setOf(AuditAction.RESTRICTED, AuditAction.SIMULATED),
                    limit = 6,
                ),
            )
        }
    }
    val report by produceState(IntArray(REPORT_DAYS), auditVersion) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val counts = IntArray(REPORT_DAYS)
            for ((ts, _) in app.audit.recentEventTimestamps(ReportMath.windowStart(now, REPORT_DAYS, tz))) {
                val i = ReportMath.dayIndex(ts, now, REPORT_DAYS, tz)
                if (i in 0 until REPORT_DAYS) counts[i]++
            }
            counts
        }
    }
    val coverage = remember(config) {
        val counts = PolicySummary.PRIVACY_CATEGORIES.associateWith { 0 }.toMutableMap()
        var protectedApps = 0
        for ((pkg, p) in config.policies) {
            val active = PolicySummary.activeCategories(pkg, p, config.global)
            if (active.isNotEmpty()) protectedApps++
            for (c in active) counts[c] = counts.getValue(c) + 1
        }
        protectedApps to counts
    }
    val (protectedApps, perCategory) = coverage

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
        item {
            Row(
                Modifier.padding(start = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(painterResource(R.drawable.ic_notification), null, tint = MaterialTheme.colorScheme.primary)
                Text("AppGuard", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            HeroCard(
                moduleActive = module.isActive,
                enforcing = config.global.masterEnabled,
                protectedApps = protectedApps,
                weeklyEvents = report.sum(),
                onApps = { onOpenTab(Screen.Apps(protectedOnly = true)) },
                onEvents = { onOpenTab(Screen.Audit(weekly = true)) },
                onToggle = { on -> app.policies.updateGlobal { it.copy(masterEnabled = on) } },
            )
        }
        if (publish.error != null || (!publish.remoteAvailable && module.isActive)) item {
            SectionCard("Configuration not shared", icon = Icons.Filled.Warning) {
                StatusLine(publish.error ?: "Scoped apps cannot read the configuration yet.", Tone.BAD)
            }
        }
        item { PrivacyReportCard(report, tz) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Privacy controls", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { onOpenTab(Screen.Apps()) }) { Text("Manage apps") }
            }
            CoverageGrid(perCategory) { onOpenTab(Screen.Apps(category = it)) }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Recently protected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { onOpenTab(Screen.Audit()) }) { Text("See all") }
            }
        }
        if (recent.isEmpty()) item {
            EmptyState(
                AppIcons.Shield,
                "Nothing blocked yet",
                "Accesses that a policy restricts or replaces appear here. The audit log also lists calls that were only observed.",
            )
        }
        items(recent) { e -> RecentEventRow(e, onClick = { onOpenApp(e.packageName) }) }
        item {
            SectionCard("Help") {
                Expandable("Troubleshooting") {
                    Bullet("A policy applies only if the app is also ticked in AppGuard's scope in the LSPosed/Vector manager.")
                    Bullet("Most hooks are installed when the app process starts: force-stop the app after enabling its policy.")
                    Bullet("Each policy page shows whether hooks initialized in that app and when they last reported.")
                    Bullet("If an app misbehaves, switch its policy off (or use the kill switch); the app keeps its normal behavior on next start.")
                }
                Text(
                    "libxposed API ${module.hookApiVersion.takeIf { module.isActive } ?: "-"}" +
                        (module.frameworkName.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "") +
                        " · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" +
                        (publish.lastPublishedAt.takeIf { it > 0 }?.let { " · config shared ${formatTime(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun HeroCard(moduleActive: Boolean, enforcing: Boolean, protectedApps: Int, weeklyEvents: Int, onApps: () -> Unit, onEvents: () -> Unit, onToggle: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val container = when {
        !moduleActive -> cs.errorContainer
        enforcing -> cs.primary
        else -> cs.tertiaryContainer
    }
    val content = when {
        !moduleActive -> cs.onErrorContainer
        enforcing -> cs.onPrimary
        else -> cs.onTertiaryContainer
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(
            Modifier.fillMaxWidth().drawBehind {
                val center = Offset(size.width, size.height * 1.2f)
                repeat(7) { i ->
                    drawCircle(content.copy(alpha = 0.09f), (72 + i * 18).dp.toPx(), center, style = Stroke(1.dp.toPx()))
                }
            }.padding(20.dp),
        ) {
            if (!moduleActive) {
                Icon(Icons.Filled.Warning, null)
                Text("Module not active", style = MaterialTheme.typography.titleLarge)
                Text("Enable AppGuard in the LSPosed/Vector manager, then force-stop and reopen AppGuard.",
                    style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (enforcing) "Protection active" else "Protection paused",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        when {
                            !enforcing -> "All policies are paused."
                            protectedApps == 0 -> "Choose apps to protect in Apps."
                            else -> "Switch off to pause all policies."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = enforcing, onCheckedChange = onToggle,
                    modifier = Modifier.semantics { contentDescription = "Enforce policies" },
                    colors = SwitchDefaults.colors(checkedTrackColor = content, checkedThumbColor = container),
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HeroStat("$protectedApps", if (protectedApps == 1) "Protected app" else "Protected apps", Modifier.weight(1f).clickable(onClick = onApps))
                Spacer(Modifier.width(1.dp).height(40.dp).background(content.copy(alpha = 0.3f)))
                HeroStat("$weeklyEvents", "Events in 7 days", Modifier.weight(1f).clickable(onClick = onEvents).padding(start = 20.dp))
            }
        }
    }
}

@Composable
private fun HeroStat(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun CoverageGrid(counts: Map<Category, Int>, onClick: (Category) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in PolicySummary.PRIVACY_CATEGORIES.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in row) {
                    val n = counts[c] ?: 0
                    val on = n > 0
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (on) cs.surfaceContainerLow else cs.surfaceContainer)
                            .clickable { onClick(c) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            AppIcons.forCategory(c), contentDescription = null,
                            tint = if (on) cs.primary else cs.outline,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                        Column {
                            Text(
                                if (c == Category.CONTACTS) "Contacts" else c.label,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                when (n) { 0 -> "Not limited"; 1 -> "1 app"; else -> "$n apps" },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (on) cs.primary else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PrivacyReportCard(report: IntArray, tz: TimeZone) {
    val progress by animateFloatAsState(if (report.sum() > 0) 1f else 0f, tween(450), label = "Weekly report")
    if (report.sum() == 0) return
    val maxCount = report.max().coerceAtLeast(1)
    val dayLabels = remember(report) {
        val cal = Calendar.getInstance(tz).apply { timeInMillis = ReportMath.windowStart(System.currentTimeMillis(), REPORT_DAYS, tz) }
        val fmt = SimpleDateFormat("EEE", Locale.getDefault())
        (0 until REPORT_DAYS).map { fmt.format(Date(cal.timeInMillis)).also { cal.add(Calendar.DAY_OF_YEAR, 1) } }
    }
    val cs = MaterialTheme.colorScheme
    SectionCard("Activity over the last 7 days") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            for (i in 0 until REPORT_DAYS) {
                val today = i == REPORT_DAYS - 1
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (report[i] > 0) report[i].toString() else "", style = MaterialTheme.typography.labelSmall)
                    Box(
                        Modifier
                            .padding(top = 2.dp)
                            .width(24.dp)
                            .height((report[i].toFloat() / maxCount * 64 * progress).dp.coerceAtLeast(4.dp))
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (report[i] == 0) cs.outlineVariant else if (today) cs.primary else cs.primary.copy(alpha = 0.55f)),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        dayLabels[i],
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (today) FontWeight.Bold else FontWeight.Normal,
                        color = if (today) cs.onSurface else cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentEventRow(e: AuditEvent, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (container, content) = when (e.action) {
        AuditAction.RESTRICTED -> cs.primaryContainer to cs.onPrimaryContainer
        AuditAction.SIMULATED -> cs.tertiaryContainer to cs.onTertiaryContainer
        else -> cs.surfaceVariant to cs.onSurfaceVariant
    }
    ListItem(
        overlineContent = { Text("${e.category.label} · ${e.action.label()}") },
        headlineContent = { Text(e.api, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                "${e.packageName} · ${formatTime(e.timestamp)}" + if (e.count > 1) " · ×${e.count}" else "",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { IconBadge(AppIcons.forCategory(e.category), container, content) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    )
}

fun AuditAction.label(): String = when (this) {
    AuditAction.OBSERVED -> "Observed"
    AuditAction.RESTRICTED -> "Restricted"
    AuditAction.SIMULATED -> "Simulated"
    AuditAction.HOOK_INSTALLED -> "Hook installed"
    AuditAction.HOOK_FAILED -> "Hook failed"
    AuditAction.HOOK_ERROR -> "Hook error"
}
