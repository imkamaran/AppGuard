package io.github.imkamaran.appguard.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.imkamaran.appguard.apps.InstalledApp
import androidx.compose.ui.text.style.TextOverflow
import io.github.imkamaran.appguard.policy.PolicySummary
import io.github.imkamaran.appguard.policy.RestartAdvisor
import io.github.imkamaran.appguard.policy.Templates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class AppFilter(val label: String) { ALL("All"), PROTECTED("Protected"), USER("User"), SYSTEM("System"), POLICY("With policy") }

private enum class AppSort(val label: String) { NAME("Name"), PROTECTION("Protection"), RECENT("Recent activity") }

@Composable
fun AppListScreen(modifier: Modifier, initial: Screen.Apps, onOpenApp: (String) -> Unit) {
    val app = appGuard()
    val config by app.policies.state.collectAsStateWithLifecycle()
    val auditVersion by app.audit.version.collectAsStateWithLifecycle()
    val apps by produceState<List<InstalledApp>?>(null) { value = app.apps.load() }
    val hookTimes by produceState(emptyMap<String, Long>(), auditVersion) {
        value = withContext(Dispatchers.IO) { app.audit.allLastHookReportTimes() }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(when {
        initial.protectedOnly -> AppFilter.PROTECTED
        initial.category != null -> AppFilter.ALL
        else -> AppFilter.USER
    }) }
    var category by rememberSaveable { mutableStateOf(initial.category) }
    var sort by rememberSaveable { mutableStateOf(AppSort.NAME) }
    var pin by rememberSaveable { mutableStateOf(true) }
    var sortMenu by remember { mutableStateOf(false) }
    val activity by produceState(emptyMap<String, Long>(), auditVersion, sort) {
        if (sort == AppSort.RECENT) value = withContext(Dispatchers.IO) { app.audit.latestActivity() }
    }
    val coverage = remember(config.policies, config.global) {
        config.policies.mapValues { (pkg, p) -> PolicySummary.activeCategories(pkg, p, config.global) }
    }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showTemplatePicker by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        TabHeader("Apps") {
            TextButton(onClick = {
                selecting = !selecting
                if (!selecting) selected = emptySet()
            }) { Text(if (selecting) "Cancel" else "Select") }
        }
        TabSearch(query, "Search by name or package") { query = it }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            category?.let { c ->
                FilterChip(selected = true, onClick = { category = null }, label = { Text("${c.label} ×") })
            }
            for (f in AppFilter.entries) FilterChip(selected = filter == f && category == null,
                onClick = { filter = f; category = null }, label = { Text(f.label) })
        }

        val list = apps
        if (list == null) {
            LoadingRows()
            return
        }
        val q = query.trim().lowercase()
        val shown = remember(list, q, filter, category, sort, pin, coverage, activity) {
            val matches = list.filter { a ->
                val active = coverage[a.packageName].orEmpty()
                val matchesFilter = when (filter) {
                    AppFilter.ALL -> true
                    AppFilter.POLICY -> a.packageName in coverage
                    AppFilter.PROTECTED -> active.isNotEmpty()
                    AppFilter.USER -> !a.isSystem
                    AppFilter.SYSTEM -> a.isSystem
                }
                matchesFilter && (category?.let { it in active } ?: true) &&
                    (q.isEmpty() || a.label.contains(q, ignoreCase = true) || a.packageName.contains(q, ignoreCase = true))
            }
            val byChoice: Comparator<InstalledApp> = when (sort) {
                AppSort.NAME -> compareBy<InstalledApp> { it.label.lowercase() }
                AppSort.PROTECTION -> compareByDescending { coverage[it.packageName].orEmpty().size }
                AppSort.RECENT -> compareByDescending { activity[it.packageName] ?: 0L }
            }
            matches.sortedWith(compareByDescending<InstalledApp> {
                pin && coverage[it.packageName].orEmpty().isNotEmpty()
            }.then(byChoice).thenBy { it.label.lowercase() })
        }

        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (shown.size == 1) "1 app" else "${shown.size} apps", Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Box {
                TextButton(onClick = { sortMenu = true }) { Text("Sort by ${sort.label.lowercase()} ▾") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    for (choice in AppSort.entries) DropdownMenuItem(
                        text = { Text(choice.label) },
                        trailingIcon = { if (choice == sort) Text("✓") },
                        onClick = { sort = choice; sortMenu = false },
                    )
                    DropdownMenuItem(
                        text = { Text("Pin protected apps") },
                        trailingIcon = { Checkbox(checked = pin, onCheckedChange = null) },
                        onClick = { pin = !pin; sortMenu = false },
                    )
                }
            }
        }

        if (selecting) {
            val shownPkgs = shown.map { it.packageName }.toSet()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    selected = if (selected.containsAll(shownPkgs)) emptySet() else shownPkgs
                }) { Text(if (selected.containsAll(shownPkgs)) "Deselect all" else "Select all") }
                Spacer(Modifier.weight(1f))
                Text("${selected.size} selected", style = MaterialTheme.typography.labelMedium)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { app.policies.bulkSetEnabled(selected.toList(), true); selecting = false; selected = emptySet() },
                    enabled = selected.isNotEmpty(),
                ) { Text("Enable") }
                OutlinedButton(
                    onClick = { app.policies.bulkSetEnabled(selected.toList(), false); selecting = false; selected = emptySet() },
                    enabled = selected.isNotEmpty(),
                ) { Text("Disable") }
                OutlinedButton(
                    onClick = { showTemplatePicker = true },
                    enabled = selected.isNotEmpty(),
                ) { Text("Template…") }
            }
        }

        if (shown.isEmpty()) {
            EmptyState(
                Icons.Filled.Search,
                "No matching apps",
                when {
                    q.isNotEmpty() -> "Nothing matches \"${query.trim()}\" with this filter."
                    category != null -> "No apps limit this category yet. Choose All to set up a policy."
                    filter == AppFilter.PROTECTED -> "Enable a privacy control in an app’s policy to see it here."
                    else -> "Try a different app filter."
                },
            )
            return
        }

        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.packageName }) { a ->
                val p = config.policies[a.packageName]
                val needsRestart = p?.let { RestartAdvisor.needsRestart(it, hookTimes[a.packageName]) } == true
                val isSelected = a.packageName in selected
                val active = coverage[a.packageName].orEmpty()
                ListItem(
                    headlineContent = { Text(a.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column {
                            Text(a.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            CategoryBadges(active, Modifier.padding(top = 4.dp))
                        }
                    },
                    leadingContent = {
                        if (selecting) Checkbox(checked = isSelected, onCheckedChange = null)
                        else AppIcon(a.packageName)
                    },
                    trailingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End) {
                            if (needsRestart) StatusPill("Restart", Tone.WARN)
                            when {
                                a.protectedReason != null -> StatusPill("Exempt", Tone.NEUTRAL)
                                p == null -> Unit
                                active.isNotEmpty() -> StatusPill("Protected", Tone.GOOD)
                                p.enabled && config.global.masterEnabled -> StatusPill("Audit only", Tone.NEUTRAL)
                                p.enabled -> StatusPill("Paused", Tone.WARN)
                                else -> StatusPill("Policy off", Tone.NEUTRAL)
                            }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.tabRowShape().clickable {
                        if (selecting) selected = if (isSelected) selected - a.packageName else selected + a.packageName
                        else onOpenApp(a.packageName)
                    },
                )
            }
        }
    }

    if (showTemplatePicker) {
        val templates = Templates.all(config.templates)
        AlertDialog(
            onDismissRequest = { showTemplatePicker = false },
            title = { Text("Apply template to ${selected.size} apps") },
            text = {
                Column {
                    for (t in templates) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                app.policies.bulkApplyTemplate(selected.toList(), t)
                                showTemplatePicker = false; selecting = false; selected = emptySet()
                            }.padding(vertical = 10.dp),
                        ) {
                            Text(t.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if (templates.isEmpty()) Text("No templates yet. Save one from a policy editor.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showTemplatePicker = false }) { Text("Cancel") } },
        )
    }
}
