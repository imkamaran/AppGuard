package io.github.imkamaran.appguard.ui

import android.net.Uri
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import io.github.imkamaran.appguard.policy.ReportMath
import java.util.TimeZone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.imkamaran.appguard.audit.AuditFilter
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.AuditEvent
import io.github.imkamaran.appguard.policy.AuditExport
import io.github.imkamaran.appguard.policy.Category
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Range(val label: String, val millis: Long) {
    HOUR("1 h", 3_600_000L), DAY("24 h", 86_400_000L), WEEK("7 days", 7 * 86_400_000L), ALL("All", 0L)
}

private enum class ActionFilter(val label: String, val actions: Set<AuditAction>) {
    ANY("Any action", emptySet()),
    MODIFIED("Modified", setOf(AuditAction.RESTRICTED, AuditAction.SIMULATED)),
    OBSERVED("Observed", setOf(AuditAction.OBSERVED)),
    HOOKS("Hook status", setOf(AuditAction.HOOK_INSTALLED, AuditAction.HOOK_FAILED, AuditAction.HOOK_ERROR)),
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AuditScreen(modifier: Modifier, weekly: Boolean = false) {
    val app = appGuard()
    val context = LocalContext.current
    val version by app.audit.version.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var categories by rememberSaveable { mutableStateOf(emptySet<Category>()) }
    var privacyOnly by rememberSaveable { mutableStateOf(weekly) }
    var range by rememberSaveable { mutableStateOf(if (weekly) Range.WEEK else Range.ALL) }
    var action by rememberSaveable { mutableStateOf(ActionFilter.ANY) }
    var pkg by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var pkgMenu by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<AuditEvent?>(null) }
    var grouped by rememberSaveable { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun filter(limit: Int) = AuditFilter(
        query = query,
        categories = if (privacyOnly && categories.isEmpty()) Category.entries.toSet() - Category.SYSTEM else categories,
        packageName = pkg,
        actions = action.actions,
        since = when (range) {
            Range.ALL -> 0L
            Range.WEEK -> ReportMath.windowStart(System.currentTimeMillis(), 7, TimeZone.getDefault())
            else -> System.currentTimeMillis() - range.millis
        },
        limit = limit,
    )

    var loaded by remember { mutableStateOf(false) }
    val events by produceState(emptyList<AuditEvent>(), version, query, categories, range, action, pkg, privacyOnly) {
        value = withContext(Dispatchers.IO) { app.audit.query(filter(500)) }
        loaded = true
    }
    val packages by produceState(emptyList<String>(), version) { value = withContext(Dispatchers.IO) { app.audit.eventPackages() } }
    val timeline by produceState(emptyMap<Category, IntArray>(), version, pkg) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            app.audit.categoryTimeline(now - INSIGHT_DAYS * 86_400_000L, now, INSIGHT_BUCKETS, pkg)
        }
    }
    val labels by produceState(emptyMap<String, String>(), packages) {
        value = packages.associateWith { app.apps.find(it)?.label ?: it }
    }
    val days = remember(events, grouped) {
        val today = ReportMath.windowStart(System.currentTimeMillis(), 1, TimeZone.getDefault())
        val yesterday = ReportMath.windowStart(System.currentTimeMillis(), 2, TimeZone.getDefault())
        events.sortedByDescending { it.timestamp }.groupBy {
            when {
                it.timestamp >= today -> "Today"
                it.timestamp >= yesterday -> "Yesterday"
                else -> "Earlier"
            }
        }.mapValues { (_, rows) ->
            if (grouped) groupEvents(rows) else rows.map { EventGroup(it, it.count, it.timestamp) }
        }
    }

    fun export(uri: Uri?, csv: Boolean) {
        if (uri == null) return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val all = app.audit.query(filter(100_000))
                    val text = if (csv) AuditExport.toCsv(all) else AuditExport.toJson(all)
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    all.size
                }
            }
            snackbar.showSnackbar(result.fold({ "Exported $it events." }, { "Export failed: ${it.message}" }))
        }
    }

    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { export(it, csv = false) }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { export(it, csv = true) }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())

    // The root Scaffold already applies system-bar insets.
    Scaffold(modifier, snackbarHost = { SnackbarHost(snackbar) }, contentWindowInsets = WindowInsets(0)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabHeader("Audit log") {
                val filterCount = listOf(categories.isNotEmpty() || privacyOnly, pkg != null, action != ActionFilter.ANY, range != Range.ALL).count { it }
                TextButton(onClick = { showFilters = true }) {
                    Text(when {
                        privacyOnly && categories.isEmpty() && range == Range.WEEK && filterCount == 2 -> "Filters · 7 days"
                        filterCount == 0 -> "Filters"
                        else -> "Filters ($filterCount)"
                    })
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Export JSON") }, onClick = { menu = false; jsonLauncher.launch("appguard-audit-$stamp.json") })
                        DropdownMenuItem(text = { Text("Export CSV") }, onClick = { menu = false; csvLauncher.launch("appguard-audit-$stamp.csv") })
                        DropdownMenuItem(
                            text = { Text("Delete events…") },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            onClick = { menu = false; confirmClear = true },
                        )
                    }
                }
            }
            TabSearch(query, "Search apps, APIs or details") { query = it }
            Spacer(Modifier.height(6.dp))
            if (timeline.isNotEmpty() && query.isBlank()) {
                Insights(timeline, selectedCategories = categories) { c ->
                    categories = if (c in categories) categories - c else categories + c
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Events", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FilterChip(selected = grouped, onClick = { grouped = !grouped },
                    label = { Text(if (grouped) "Grouped" else "Group repeats") })
            }
            if (!loaded) {
                LoadingRows()
            } else if (events.isEmpty()) {
                EmptyState(AppIcons.Shield, "No matching events",
                    if (query.isNotBlank() || privacyOnly || categories.isNotEmpty() || range != Range.ALL || pkg != null || action != ActionFilter.ANY)
                        "Try another search or reset the filters."
                    else "Recorded app activity will appear here.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    for ((day, rows) in days) {
                        item {
                            Text(day, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        items(rows) { group ->
                            val event = group.latest.copy(count = group.total)
                            AuditRow(event, labels[event.packageName], formatRange(group.earliest, event.timestamp)) {
                                selected = event
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilters) {
        AlertDialog(
            onDismissRequest = { showFilters = false },
            title = { Text("Filter events") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("App", style = MaterialTheme.typography.titleSmall)
                    Box {
                        FilterChip(selected = pkg != null, onClick = { pkgMenu = true }, label = { Text(pkg ?: "All apps", maxLines = 1) })
                        DropdownMenu(expanded = pkgMenu, onDismissRequest = { pkgMenu = false }) {
                            DropdownMenuItem(text = { Text("All apps") }, onClick = { pkg = null; pkgMenu = false })
                            for (p in packages) DropdownMenuItem(text = { Text(p) }, onClick = { pkg = p; pkgMenu = false })
                        }
                    }
                    Text("Time range", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (r in Range.entries) FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r.label) })
                    }
                    Text("Action", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (a in ActionFilter.entries) FilterChip(selected = action == a, onClick = { action = a }, label = { Text(a.label) })
                    }
                    Text("Categories", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = privacyOnly && categories.isEmpty(),
                            onClick = {
                                privacyOnly = !(privacyOnly && categories.isEmpty())
                                categories = emptySet()
                            },
                            label = { Text("All privacy categories") },
                        )
                        for (c in Category.entries) FilterChip(
                            selected = c in categories,
                            onClick = {
                                if (c == Category.SYSTEM) privacyOnly = false
                                categories = if (c in categories) categories - c else categories + c
                            },
                            label = { Text(c.label) },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFilters = false }) { Text("Done") } },
            dismissButton = {
                TextButton(onClick = {
                    pkg = null
                    privacyOnly = false
                    categories = emptySet()
                    range = Range.ALL
                    action = ActionFilter.ANY
                }) { Text("Reset filters") }
            },
        )
    }

    selected?.let { e ->
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon(e.packageName)
                    Text(labels[e.packageName] ?: e.packageName, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    OutcomePill(e)
                }
                Spacer(Modifier.height(16.dp))
                KeyValue("Package", e.packageName)
                KeyValue("Latest event", formatTime(e.timestamp))
                KeyValue("Process ID", e.pid.toString())
                KeyValue("Category", e.category.label)
                KeyValue("API / event", e.api)
                KeyValue("Policy", e.policy.name)
                KeyValue("Action", e.action.label())
                KeyValue("Occurrences", e.count.toString())
                if (e.detail.isNotEmpty()) KeyValue("Detail", e.detail)
                TextButton(onClick = { selected = null }) { Text("Close") }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(if (pkg == null) "Delete all events?" else "Delete events for $pkg?") },
            text = { Text("Deleted events cannot be recovered. Hook status for the affected apps is reset too.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    val target = pkg
                    scope.launch { withContext(Dispatchers.IO) { app.audit.clear(target) } }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AuditRow(event: AuditEvent, label: String?, time: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(
        Modifier.fillMaxWidth().tabRowShape().background(cs.surfaceContainerLow)
            .clickable(onClick = onClick).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(event.packageName, 32.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${event.category.label} · ${event.action.label()}", Modifier.weight(1f),
                    style = type.labelMedium, color = cs.primary)
                OutcomePill(event)
            }
            Text(label ?: event.packageName, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(event.api, style = type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (label != null && label != event.packageName) Text(event.packageName, style = type.bodySmall, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (event.count > 1) "×${event.count} · $time" else time,
                Modifier.padding(top = 4.dp), style = type.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

private const val INSIGHT_DAYS = 7
private const val INSIGHT_BUCKETS = 28 // 6-hour slices

/** "date time" for one instant; "date time – time" when both ends fall on the same day. */
private fun formatRange(start: Long, end: Long): String {
    if (start == end) return formatTime(end)
    val day = SimpleDateFormat("yyyyMMdd", Locale.US)
    if (day.format(Date(start)) != day.format(Date(end))) return "${formatTime(start)} – ${formatTime(end)}"
    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM)
    return "${formatTime(start)} – ${time.format(Date(end))}"
}

/** Repeated identical accesses shown as one row. */
private data class EventGroup(val latest: AuditEvent, val total: Int, val earliest: Long)

private fun groupEvents(events: List<AuditEvent>): List<EventGroup> =
    events.groupBy { listOf(it.packageName, it.category, it.api, it.action, it.outcome, it.detail) }
        .values
        .map { list -> EventGroup(list.maxBy { it.timestamp }, list.sumOf { it.count }, list.minOf { it.timestamp }) }
        .sortedByDescending { it.latest.timestamp }

/** One card per category with a 7-day sparkline; tapping filters the log by that category. */
@Composable
private fun Insights(timeline: Map<Category, IntArray>, selectedCategories: Set<Category>, onToggle: (Category) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((c, buckets) in timeline.entries.sortedByDescending { it.value.sum() }) {
            val on = c in selectedCategories
            Column(
                Modifier
                    .width(166.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (on) cs.secondaryContainer else cs.surfaceContainerLow)
                    .clickable { onToggle(c) }
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.forCategory(c), contentDescription = null, modifier = Modifier.size(16.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(c.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${buckets.sum()}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Sparkline(buckets, cs.primary, Modifier.fillMaxWidth().height(28.dp))
                Text("last $INSIGHT_DAYS days", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Sparkline(values: IntArray, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val max = values.max().coerceAtLeast(1).toFloat()
        val step = if (values.size > 1) size.width / (values.size - 1) else size.width
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * step
            val y = size.height - (v / max) * (size.height - 2f) - 1f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun OutcomePill(e: AuditEvent) {
    val tone = when (e.outcome) {
        io.github.imkamaran.appguard.policy.Outcome.SUCCEEDED -> if (e.action == AuditAction.OBSERVED) Tone.NEUTRAL else Tone.GOOD
        io.github.imkamaran.appguard.policy.Outcome.FAILED -> Tone.BAD
        io.github.imkamaran.appguard.policy.Outcome.UNDETERMINED -> Tone.WARN
    }
    StatusPill(e.outcome.name.lowercase(), tone)
}
