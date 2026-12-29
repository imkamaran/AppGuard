package io.github.imkamaran.appguard.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import io.github.imkamaran.appguard.policy.PolicyClone
import io.github.imkamaran.appguard.policy.ProtectedPackages
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.imkamaran.appguard.ModuleStatus
import io.github.imkamaran.appguard.apps.InstalledApp
import io.github.imkamaran.appguard.apps.RootShell
import io.github.imkamaran.appguard.audit.HookStatus
import io.github.imkamaran.appguard.policy.AppListPolicy
import io.github.imkamaran.appguard.policy.AppPolicy
import io.github.imkamaran.appguard.policy.CarrierProfiles
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.CityPresets
import io.github.imkamaran.appguard.policy.ContactSources
import io.github.imkamaran.appguard.policy.DeviceProfiles
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.IdentifierPolicy
import io.github.imkamaran.appguard.policy.IdentityPersonas
import io.github.imkamaran.appguard.policy.Implementation
import io.github.imkamaran.appguard.policy.LocalePolicy
import io.github.imkamaran.appguard.policy.LocaleProfiles
import io.github.imkamaran.appguard.policy.LocationPolicy
import io.github.imkamaran.appguard.policy.LocationSpec
import io.github.imkamaran.appguard.policy.MediaPolicy
import io.github.imkamaran.appguard.policy.MediaSources
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.PolicyResolver
import io.github.imkamaran.appguard.policy.PolicySummary
import io.github.imkamaran.appguard.policy.RestartAdvisor
import io.github.imkamaran.appguard.policy.SavedLocation
import io.github.imkamaran.appguard.policy.SensorGroups
import io.github.imkamaran.appguard.policy.SyntheticIds
import io.github.imkamaran.appguard.policy.TelephonyPolicy
import io.github.imkamaran.appguard.policy.Templates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PolicyEditorScreen(page: Screen.Policy, onBack: () -> Unit) {
    val packageName = page.packageName
    val feedback = LocalHapticFeedback.current
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val dirty = page.draft != null
    fun leave() {
        if (page.draft != null) confirmDiscard = true else onBack()
    }
    BackHandler(enabled = dirty) { leave() }
    val app = appGuard()
    val config by app.policies.state.collectAsStateWithLifecycle()
    val module by ModuleStatus.state.collectAsStateWithLifecycle()
    val auditVersion by app.audit.version.collectAsStateWithLifecycle()
    val info by produceState<InstalledApp?>(null, packageName) { value = app.apps.find(packageName) }
    val hooks by produceState(emptyList<HookStatus>(), packageName, auditVersion) {
        value = withContext(Dispatchers.IO) { app.audit.hookStatus(packageName) }
    }
    val stored = config.policies[packageName]
    val baseline = stored ?: remember(packageName) { AppPolicy(packageName) }
    val policy = page.draft ?: baseline
    val resolution = PolicyResolver.resolve(packageName, policy, config.global)
    val protectedReason = ProtectedPackages.reason(packageName)
    val editable = protectedReason == null
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var showApplyTemplate by remember { mutableStateOf(false) }
    var showSaveTemplate by remember { mutableStateOf(false) }
    var showCopyFrom by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val lastHookReport by produceState<Long?>(null, packageName, auditVersion) {
        value = withContext(Dispatchers.IO) { app.audit.lastHookReportTime(packageName) }
    }
    // No report at all is already explained by the runtime status card.
    val needsRestart = lastHookReport != null && stored?.let { RestartAdvisor.needsRestart(it, lastHookReport) } == true
    LaunchedEffect(module.isActive) { if (module.isActive) ModuleStatus.refreshScope() }
    val inScope = packageName in module.scope

    fun update(transform: (AppPolicy) -> AppPolicy) {
        if (!editable) return
        val next = transform(page.draft ?: baseline)
        page.draft = next.takeUnless { it == baseline }
    }

    fun requestScope() {
        scope.launch {
            snackbar.showSnackbar("Confirm the scope request in the Vector/LSPosed notification.")
            val error = ModuleStatus.requestScope(listOf(packageName))
            snackbar.showSnackbar(error?.let { "Not added to scope: $it" } ?: "Added to AppGuard's scope. Restart the app to apply.")
        }
    }

    fun save() {
        val draft = page.draft ?: return
        if (!editable) return
        app.policies.updatePolicy(packageName) { current ->
            if (draft.identifiers.seed.isBlank()) draft.copy(identifiers = draft.identifiers.copy(seed = current.identifiers.seed))
            else draft
        }
        page.draft = null
        feedback.performHapticFeedback(HapticFeedbackType.LongPress)
        if (draft.enabled && stored?.enabled != true && module.isActive && !inScope) requestScope()
        else scope.launch { snackbar.showSnackbar("Policy saved") }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard unsaved changes?") },
            text = { Text("Your saved policy will stay as it is.") },
            confirmButton = { TextButton(onClick = { page.draft = null; onBack() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
        )
    }

    Scaffold(
        bottomBar = {
            if (dirty) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Unsaved changes", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { page.draft = null }) { Text("Discard") }
                    Button(onClick = ::save) { Text("Save") }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text("App policy", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (editable) {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Copy settings from another app…") }, onClick = { menu = false; showCopyFrom = true })
                            DropdownMenuItem(text = { Text("Apply template…") }, onClick = { menu = false; showApplyTemplate = true })
                            DropdownMenuItem(text = { Text("Save as template…") }, onClick = { menu = false; showSaveTemplate = true })
                            if (stored != null && !dirty) {
                                DropdownMenuItem(
                                    text = { Text("Delete policy") },
                                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (resolution != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(packageName, 56.dp)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info?.label ?: packageName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                Text(packageName, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        if (protectedReason != null) {
                            StatusLine("AppGuard never hooks this package: $protectedReason", Tone.NEUTRAL)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (policy.enabled) "Policy enabled" else "Policy disabled", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        when {
                                            dirty -> "Save to apply your changes."
                                            !policy.enabled -> "This app keeps its normal behavior."
                                            !module.isActive -> "The module is inactive."
                                            !config.global.masterEnabled -> "Protection is paused globally."
                                            !inScope -> "Add this app to the module scope."
                                            else -> "Protection is active."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Switch(checked = policy.enabled, onCheckedChange = { on ->
                                    update { it.copy(enabled = on) }
                                })
                            }
                            if (module.isActive) {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        if (inScope) StatusLine("In AppGuard's scope.", Tone.GOOD)
                                        else StatusLine("Not in AppGuard's scope: the policy cannot load in this app.", if (policy.enabled) Tone.BAD else Tone.NEUTRAL)
                                    }
                                    if (inScope) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val error = ModuleStatus.removeScope(listOf(packageName))
                                                snackbar.showSnackbar(error?.let { "Could not remove: $it" } ?: "Removed from scope; takes effect on the app's next start.")
                                            }
                                        }) { Text("Remove") }
                                    } else {
                                        OutlinedButton(onClick = { requestScope() }) { Text("Add to scope") }
                                    }
                                }
                            }
                            val active = resolution?.let { PolicySummary.activeCategories(it.effective) }.orEmpty()
                            if (active.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Text(if (dirty) "Policy preview" else "Configured protections", style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.height(6.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (c in active) CategoryChip(c)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showApplyTemplate = true }) { Text("Apply template") }
                                OutlinedButton(onClick = { showCopyFrom = true }) { Text("Copy from app") }
                            }
                        }
                    }
                }
            }
            if (needsRestart) item {
                SectionCard("Restart needed", icon = Icons.Filled.Refresh) {
                    StatusLine("Policy changed since last app start. Force-stop the app for all changes to take effect.", Tone.WARN)
                }
            }
            if (editable) item {
                RuntimeCard(stored?.enabled == true, inScope || !module.isActive, hooks) {
                    scope.launch {
                        val r = RootShell.forceStop(packageName)
                        snackbar.showSnackbar(
                            if (r.isSuccess) "App stopped; its next start applies the policy."
                            else "Could not stop the app: ${r.exceptionOrNull()?.message}",
                        )
                    }
                }
            }
            if (resolution != null && resolution.issues.isNotEmpty()) item {
                SectionCard("Not applied") {
                    for (issue in resolution.issues) StatusLine(issue, Tone.WARN)
                }
            }
            item { PolicyHeading("Location, network and identity") }
            if (editable) item {
                PersonaSection(onApply = { persona ->
                    update { IdentityPersonas.apply(persona, it) }
                    scope.launch { snackbar.showSnackbar("Persona added to draft. Save before restarting the app.") }
                }, onRotate = {
                    update { it.copy(identifiers = it.identifiers.copy(seed = SyntheticIds.newSeed())) }
                    scope.launch { snackbar.showSnackbar("New identity prepared. Save before restarting the app.") }
                })
            }
            item {
                LocationSection(
                    loc = policy.location,
                    editable = editable,
                    hooks = hooks,
                    saved = config.savedLocations,
                    onChange = { loc -> update { it.copy(location = loc) } },
                    onSavePlace = { app.policies.saveLocation(it) },
                    onRemovePlace = { app.policies.removeSavedLocation(it) },
                )
            }
            item {
                SettingsGroup(Category.NETWORK.label, icon = AppIcons.forCategory(Category.NETWORK), modes = listOf(policy.network.mode)) {
                    FeatureStatus(Feature.NETWORK, hooks)
                    ModeSelector(networkOptions, policy.network.mode, editable) { m -> update { it.copy(network = it.network.copy(mode = m)) } }
                    if (policy.network.mode == Mode.SIMULATE) {
                        val seed = policy.identifiers.seed
                        if (SyntheticIds.isValidSeed(seed)) {
                            KeyValue("Network name", SyntheticIds.wifiSsid(packageName, seed))
                            KeyValue("BSSID", SyntheticIds.wifiBssid(packageName, seed))
                            Hint("Derived from this app's identity; rotating the identity changes it.")
                        } else {
                            StatusLine("No identity seed yet; save the policy once to create one.", Tone.WARN)
                        }
                    }
                }
            }
            item { TelephonySection(policy, resolution?.effective, editable, hooks) { t -> update { it.copy(telephony = t) } } }
            item { LocaleSection(policy, resolution?.effective, editable, hooks) { l -> update { it.copy(locale = l) } } }
            item {
                IdentifierSection(policy, editable, hooks, onChange = { ids -> update { it.copy(identifiers = ids) } }, onRotate = {
                    update { it.copy(identifiers = it.identifiers.copy(seed = SyntheticIds.newSeed())) }
                })
            }
            item { AdvertisingSection(policy, resolution?.effective, editable, hooks) { ids -> update { it.copy(identifiers = ids) } } }
            item { PolicyHeading("Apps, content and sensors") }
            item { AppListSection(policy.appList, packageName, editable, hooks) { a -> update { it.copy(appList = a) } } }
            item {
                SettingsGroup(Category.CONTACTS.label, icon = AppIcons.forCategory(Category.CONTACTS), modes = listOf(policy.contacts.mode)) {
                    FeatureStatus(Feature.CONTACTS, hooks)
                    ModeSelector(contactsOptions, policy.contacts.mode, editable) { m -> update { it.copy(contacts = it.contacts.copy(mode = m)) } }
                    Spacer(Modifier.height(8.dp))
                    Text("Data hidden by Restrict", style = MaterialTheme.typography.titleSmall)
                    CheckGroup(ContactSources.ALL.map { Triple(it.id, it.label, it.description) }, policy.contacts.restrictedSources, editable) { id, on ->
                        update {
                            val s = it.contacts.restrictedSources
                            it.copy(contacts = it.contacts.copy(restrictedSources = if (on) s + id else s - id))
                        }
                    }
                }
            }
            item { MediaSection(policy.media, editable, hooks) { m -> update { it.copy(media = m) } } }
            item {
                SettingsGroup(Category.CLIPBOARD.label, icon = AppIcons.forCategory(Category.CLIPBOARD), modes = listOf(policy.clipboard.mode)) {
                    FeatureStatus(Feature.CLIPBOARD, hooks)
                    ModeSelector(clipboardOptions, policy.clipboard.mode, editable) { m -> update { it.copy(clipboard = it.clipboard.copy(mode = m)) } }
                }
            }
            item {
                SettingsGroup(Category.SENSORS.label, icon = AppIcons.forCategory(Category.SENSORS), modes = listOf(policy.sensors.mode)) {
                    FeatureStatus(Feature.SENSORS, hooks)
                    ModeSelector(sensorOptions, policy.sensors.mode, editable) { m -> update { it.copy(sensors = it.sensors.copy(mode = m)) } }
                    Spacer(Modifier.height(8.dp))
                    Text("Sensor groups hidden by Restrict", style = MaterialTheme.typography.titleSmall)
                    CheckGroup(SensorGroups.ALL.map { Triple(it.id, it.label, it.description) }, policy.sensors.restrictedGroups, editable) { id, on ->
                        update {
                            val g = it.sensors.restrictedGroups
                            it.copy(sensors = it.sensors.copy(restrictedGroups = if (on) g + id else g - id))
                        }
                    }
                }
            }
            item { PolicyHeading("Safety and logging") }
            item {
                SettingsGroup("Crash-loop protection", icon = AppIcons.Shield) {
                    FeatureStatus(Feature.CRASH_GUARD, hooks)
                }
            }
            item {
                SettingsGroup("Audit logging", icon = Icons.Filled.Notifications, subtitle = "Records intercepted calls for this app in the local audit log. Values are redacted unless redaction is turned off in Settings; clipboard contents and real identifiers are never recorded.") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Log events for this app", Modifier.weight(1f))
                        Switch(checked = policy.auditEnabled, enabled = editable, onCheckedChange = { on -> update { it.copy(auditEnabled = on) } })
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete policy?") },
            text = { Text("All settings for this app, including its synthetic identity, are removed. The app gets its original behavior.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    app.policies.removePolicy(packageName)
                    onBack()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }

    if (showApplyTemplate) {
        val templates = Templates.all(config.templates)
        AlertDialog(
            onDismissRequest = { showApplyTemplate = false },
            title = { Text("Apply template") },
            text = {
                Column {
                    Hint("Simulate choices in a template use this app's own identity, device and carrier.")
                    for (t in templates) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                update { Templates.apply(t, it) }
                                showApplyTemplate = false
                                scope.launch { snackbar.showSnackbar("Template added to draft") }
                            }.padding(vertical = 10.dp),
                        ) {
                            Text(t.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showApplyTemplate = false }) { Text("Cancel") } },
        )
    }

    if (showSaveTemplate) {
        var name by remember { mutableStateOf(info?.label ?: packageName) }
        AlertDialog(
            onDismissRequest = { showSaveTemplate = false },
            title = { Text("Save as template") },
            text = {
                Column {
                    Text("Save the current choices as a reusable template. Coordinates, profiles and the identity are not included.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Template name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val t = Templates.fromPolicy(UUID.randomUUID().toString(), name.trim(), policy)
                        app.policies.addTemplate(t)
                        showSaveTemplate = false
                        scope.launch { snackbar.showSnackbar("Saved \"${t.name}\"") }
                    },
                    enabled = name.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveTemplate = false }) { Text("Cancel") } },
        )
    }

    if (showCopyFrom) {
        val sources = config.policies.keys.filter { it != packageName }.sorted()
        val labels by produceState(emptyMap<String, String>(), sources) {
            value = sources.associateWith { pkg -> app.apps.find(pkg)?.label ?: pkg }
        }
        AlertDialog(
            onDismissRequest = { showCopyFrom = false },
            title = { Text("Copy settings from") },
            text = {
                Column {
                    Hint("Copies every setting, including coordinates and profiles. This app keeps a separate identity.")
                    if (sources.isEmpty()) Text("No other app has a policy yet.", style = MaterialTheme.typography.bodyMedium)
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(sources) { pkg ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    config.policies[pkg]?.let { source ->
                                        update { PolicyClone.clone(source, packageName, SyntheticIds.newSeed()) }
                                    }
                                    showCopyFrom = false
                                    scope.launch { snackbar.showSnackbar("Copied to draft from ${labels[pkg] ?: pkg}") }
                                }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(pkg, 32.dp)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(labels[pkg] ?: pkg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(pkg, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCopyFrom = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PolicyHeading(title: String) {
    Text(title, Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
private fun CategoryChip(c: Category) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
            .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.forCategory(c), contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(c.label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Checkbox list of (id, label, description) entries; [selected] holds the checked ids. */
@Composable
private fun CheckGroup(items: List<Triple<String, String, String>>, selected: Set<String>, editable: Boolean, onToggle: (String, Boolean) -> Unit) {
    for ((id, label, description) in items) {
        val checked = id in selected
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).toggleable(value = checked, enabled = editable, role = Role.Checkbox) { onToggle(id, it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = editable)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(label)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Read-only dropdown over (key, label) pairs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(label: String, items: List<Pair<String, String>>, selected: String, editable: Boolean, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { if (editable) open = it }) {
        OutlinedTextField(
            value = items.firstOrNull { it.first == selected }?.second ?: selected,
            onValueChange = {},
            readOnly = true,
            enabled = editable,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((key, text) in items) {
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(key) })
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

@Composable
private fun PersonaSection(onApply: (io.github.imkamaran.appguard.policy.IdentityPersona) -> Unit, onRotate: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(IdentityPersonas.ALL.first().id) }
    SettingsGroup(
        "Consistent identity",
        icon = AppIcons.VerifiedUser,
        subtitle = "One tap aligns device, carrier, language and time zone, coordinates, Android ID, advertising ID and Wi-Fi into one coherent persona, with a new identity seed.",
    ) {
        Picker("Persona", IdentityPersonas.ALL.map { it.id to it.label }, selected, true) { selected = it }
        IdentityPersonas.byId(selected)?.let { Hint(it.summary) }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { IdentityPersonas.byId(selected)?.let(onApply) }) { Text("Apply persona") }
            OutlinedButton(onClick = onRotate) { Text("Rotate identity") }
        }
    }
}

@Composable
private fun TelephonySection(policy: AppPolicy, effective: EffectivePolicy?, editable: Boolean, hooks: List<HookStatus>, onChange: (TelephonyPolicy) -> Unit) {
    val t = policy.telephony
    SettingsGroup(Category.TELEPHONY.label, icon = AppIcons.forCategory(Category.TELEPHONY), modes = listOf(t.mode)) {
        FeatureStatus(Feature.TELEPHONY, hooks)
        ModeSelector(telephonyOptions, t.mode, editable) { m -> onChange(t.copy(mode = m)) }
        if (t.mode == Mode.SIMULATE) {
            Picker("Carrier", CarrierProfiles.ALL.map { it.id to "${it.label}  ·  ${it.mccMnc}" }, t.carrierProfile, editable) { id ->
                onChange(t.copy(carrierProfile = id))
            }
            val selected = CarrierProfiles.byId(t.carrierProfile)
            if (selected != null) {
                Spacer(Modifier.height(6.dp))
                KeyValue("Operator", "${selected.name} (${selected.mccMnc})")
                KeyValue("Country", selected.countryIso.uppercase())
                KeyValue("Phone number", "hidden")
                effective?.cell?.let { c -> KeyValue("Serving cell", "TAC ${c.tac} · CI ${c.eci} · PCI ${c.pci} · EARFCN ${c.earfcn}") }
            }
        }
    }
}

@Composable
private fun LocaleSection(policy: AppPolicy, effective: EffectivePolicy?, editable: Boolean, hooks: List<HookStatus>, onChange: (LocalePolicy) -> Unit) {
    val l = policy.locale
    SettingsGroup(Category.ENVIRONMENT.label, icon = AppIcons.forCategory(Category.ENVIRONMENT), modes = listOf(l.mode)) {
        FeatureStatus(Feature.LOCALE, hooks)
        ModeSelector(localeOptions, l.mode, editable) { m -> onChange(l.copy(mode = m)) }
        if (l.mode == Mode.SIMULATE) {
            val carrierSimulated = policy.telephony.mode == Mode.SIMULATE
            SwitchRow(
                "Match the simulated carrier",
                if (carrierSimulated) "Use the language and time zone of the carrier's country." else "Only applies when Phone & SIM is simulated.",
                l.matchCarrier, editable,
            ) { onChange(l.copy(matchCarrier = it)) }
            if (!l.matchCarrier || !carrierSimulated) {
                Picker("Language", LocaleProfiles.LOCALES, l.languageTag, editable) { onChange(l.copy(languageTag = it)) }
                Picker("Time zone", LocaleProfiles.TIME_ZONES.map { it to it.replace('_', ' ') }, l.timeZoneId, editable) { onChange(l.copy(timeZoneId = it)) }
            }
            if (effective != null && effective.locale == Mode.SIMULATE) {
                KeyValue("App will see", "${effective.localeTag} · ${effective.timeZoneId}")
            }
            Hint("Applies when the app starts; restart it after changing.")
        }
    }
}

@Composable
private fun AdvertisingSection(policy: AppPolicy, effective: EffectivePolicy?, editable: Boolean, hooks: List<HookStatus>, onChange: (IdentifierPolicy) -> Unit) {
    val ids = policy.identifiers
    SettingsGroup(Category.ADVERTISING.label, icon = AppIcons.forCategory(Category.ADVERTISING), modes = listOf(ids.advertisingId)) {
        FeatureStatus(Feature.ADVERTISING_ID, hooks)
        ModeSelector(advertisingOptions, ids.advertisingId, editable) { m -> onChange(ids.copy(advertisingId = m)) }
        val adId = effective?.syntheticAdId
        if (adId != null && effective.advertising != Mode.ALLOW) {
            KeyValue("Advertising ID", adId)
            KeyValue("App Set ID", effective.syntheticAppSetId ?: "-")
            KeyValue("Limit ad tracking", if (effective.advertising == Mode.RESTRICT) "on" else "off")
        }
    }
}

@Composable
private fun AppListSection(a: AppListPolicy, self: String, editable: Boolean, hooks: List<HookStatus>, onChange: (AppListPolicy) -> Unit) {
    val app = appGuard()
    var picking by remember { mutableStateOf(false) }
    SettingsGroup(Category.APPS.label, icon = AppIcons.forCategory(Category.APPS), modes = listOf(a.mode)) {
        FeatureStatus(Feature.APP_LIST, hooks)
        ModeSelector(appListOptions, a.mode, editable) { m -> onChange(a.copy(mode = m)) }
        if (a.mode == Mode.RESTRICT) {
            Spacer(Modifier.height(6.dp))
            Text("Apps that stay visible", style = MaterialTheme.typography.titleSmall)
            Hint("System apps and this app itself are always visible.")
            for (pkg in a.allowedPackages.sorted()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, 24.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(pkg, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { onChange(a.copy(allowedPackages = a.allowedPackages - pkg)) }, enabled = editable) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove $pkg")
                    }
                }
            }
            OutlinedButton(onClick = { picking = true }, enabled = editable) { Text("Add visible app") }
        }
    }
    if (picking) {
        val apps by produceState<List<InstalledApp>?>(null) { value = app.apps.load().filter { !it.isSystem && it.packageName != self } }
        var query by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Keep visible") },
            text = {
                Column {
                    OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search") }, modifier = Modifier.fillMaxWidth())
                    val list = apps.orEmpty().filter {
                        it.packageName !in a.allowedPackages && (query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true))
                    }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.packageName }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    onChange(a.copy(allowedPackages = a.allowedPackages + item.packageName))
                                    picking = false
                                }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(item.packageName, 32.dp)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun MediaSection(m: MediaPolicy, editable: Boolean, hooks: List<HookStatus>, onChange: (MediaPolicy) -> Unit) {
    SettingsGroup(Category.MEDIA.label, icon = AppIcons.forCategory(Category.MEDIA), modes = listOf(m.cameraMode, m.micMode, m.mediaStoreMode)) {
        Text("Camera", style = MaterialTheme.typography.titleSmall)
        FeatureStatus(Feature.CAMERA, hooks)
        ModeSelector(cameraOptions, m.cameraMode, editable) { onChange(m.copy(cameraMode = it)) }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Microphone", style = MaterialTheme.typography.titleSmall)
        FeatureStatus(Feature.MICROPHONE, hooks)
        ModeSelector(micOptions, m.micMode, editable) { onChange(m.copy(micMode = it)) }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Photos, videos & audio", style = MaterialTheme.typography.titleSmall)
        FeatureStatus(Feature.MEDIA_STORE, hooks)
        ModeSelector(mediaStoreOptions, m.mediaStoreMode, editable) { onChange(m.copy(mediaStoreMode = it)) }
        Spacer(Modifier.height(8.dp))
        Text("Media hidden by Restrict", style = MaterialTheme.typography.titleSmall)
        CheckGroup(MediaSources.ALL.map { Triple(it.id, it.label, it.description) }, m.restrictedMediaSources, editable) { id, on ->
            val s = m.restrictedMediaSources
            onChange(m.copy(restrictedMediaSources = if (on) s + id else s - id))
        }
        Hint("With all three selected, mixed file and download listings are hidden too.")
    }
}

@Composable
private fun RuntimeCard(enabled: Boolean, inScope: Boolean, hooks: List<HookStatus>, onRestart: () -> Unit) {
    val module by ModuleStatus.state.collectAsStateWithLifecycle()
    SettingsGroup("Runtime status", icon = AppIcons.VerifiedUser, subtitle = "Reported by the app's own process when it starts with an enabled policy.") {
        when {
            !module.isActive -> StatusLine("Module not active; nothing is enforced.", Tone.BAD)
            !enabled -> StatusLine("Policy is off; the app is not modified.", Tone.NEUTRAL)
            hooks.isEmpty() -> StatusLine(
                if (inScope) "No report from this app yet. Restart it to load the policy."
                else "No report from this app yet. Add it to AppGuard's scope, then restart it.",
                Tone.WARN,
            )
            else -> {
                val last = hooks.maxOf { it.timestamp }
                val failed = hooks.filter { !it.installed }
                StatusLine("Last start reported at ${formatTime(last)} (pid ${hooks.maxBy { it.timestamp }.pid}).", if (failed.isEmpty()) Tone.GOOD else Tone.WARN)
                for (f in failed) StatusLine("${f.feature}: ${f.detail}", Tone.BAD)
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onRestart, enabled = enabled) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Force-stop app (root)")
        }
    }
}

/** Build-time implementation status plus what this app's process reported. */
@Composable
private fun FeatureStatus(feature: Feature, hooks: List<HookStatus>, showTitle: Boolean = false) {
    if (showTitle) Text(feature.title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    when (feature.implementation) {
        Implementation.VERIFIED -> StatusLine("Enforcement verified: ${feature.verifiedOn}", Tone.GOOD)
        Implementation.UNVERIFIED -> StatusLine("Implemented; enforcement not yet verified on a device.", Tone.WARN)
        Implementation.NOT_IMPLEMENTED -> StatusLine("Not implemented in this build. These controls have no effect.", Tone.NEUTRAL)
    }
    if (feature.implementation != Implementation.NOT_IMPLEMENTED) {
        val h = hooks.firstOrNull { it.feature == feature.name }
        when {
            h == null -> StatusLine("Hooks: no report from this app yet.", Tone.NEUTRAL)
            h.installed -> StatusLine("Hooks installed at ${formatTime(h.timestamp)}: ${h.detail}", Tone.GOOD)
            else -> StatusLine("Hooks failed to install: ${h.detail}", Tone.BAD)
        }
    }
    Expandable("Interception points & limitations") {
        for (p in feature.interceptionPoints) Bullet(p)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        for (l in feature.limitations) Bullet(l)
    }
}

private val locationOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the location default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify location results."),
    ModeOption(Mode.RESTRICT, "Restrict", "No fixes from LocationManager, and Google Play services location fails as if unavailable. Geocoder returns no addresses."),
    ModeOption(Mode.SIMULATE, "Simulate", "Report the location below from LocationManager and Google Play services instead of the device's position."),
)
private val androidIdOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the identifier default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Return the real, already app-scoped Android ID."),
    ModeOption(Mode.SIMULATE, "Simulate", "Return a stable synthetic Android ID derived from this app's identity seed."),
)
private val deviceInfoOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the identifier default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Report the real manufacturer, brand, model, device and product."),
    ModeOption(Mode.SIMULATE, "Simulate", "Report the selected device profile in android.os.Build (applies at next app start)."),
)
private val advertisingOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the advertising ID default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify the Google advertising ID or App Set ID."),
    ModeOption(Mode.RESTRICT, "Restrict", "Return the zeroed ID with \"limit ad tracking\" on, as after the user deletes the ID; ad SDKs cannot link this app to others."),
    ModeOption(Mode.SIMULATE, "Simulate", "Return a stable made-up ID for this app; rotating the identity changes it."),
)
private val localeOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Do not modify the locale or time zone."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify the locale or time zone."),
    ModeOption(Mode.SIMULATE, "Simulate", "Report the language, region and time zone below as the app's defaults (applies at next app start)."),
)
private val appListOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the installed-apps default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify app lists; list queries are recorded."),
    ModeOption(Mode.RESTRICT, "Restrict", "Hide the apps you installed from this app's package queries, except those listed below."),
)
private val cameraOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the media default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow (audit only)", "The camera works normally; every time the app opens it is recorded."),
    ModeOption(Mode.RESTRICT, "Restrict", "The device looks like it has no camera; opening one fails."),
)
private val micOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the media default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow (audit only)", "The microphone works normally; every recording is recorded in the audit log."),
    ModeOption(Mode.RESTRICT, "Restrict", "Recordings never start: the app hears silence (AudioRecord) or cannot prepare (MediaRecorder)."),
)
private val mediaStoreOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the media default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify photo, video or audio library reads."),
    ModeOption(Mode.RESTRICT, "Restrict", "Library queries for the types selected below return nothing, as if the library were empty."),
)
private val clipboardOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the clipboard default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify clipboard reads."),
    ModeOption(Mode.RESTRICT, "Restrict", "The app's own clipboard reads see an empty clipboard. Copying, and pasting via the keyboard, keep working."),
)
private val networkOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the network default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify Wi-Fi details."),
    ModeOption(Mode.RESTRICT, "Restrict", "Hide the Wi-Fi name, router address, nearby networks and local IP, as Android does for apps without location permission."),
    ModeOption(Mode.SIMULATE, "Simulate", "Report a stable made-up router name and address for this app; nearby-network scans are empty."),
)
private val contactsOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the contacts default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify contacts, call log or calendar reads."),
    ModeOption(Mode.RESTRICT, "Restrict", "Reads of the data selected below return no entries, as if it were empty. Nothing is deleted."),
)
private val telephonyOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the phone & SIM default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow", "Do not modify carrier, SIM or phone-number reads."),
    ModeOption(Mode.RESTRICT, "Restrict", "Look like no SIM is inserted: no carrier, country, phone number or cell tower details. Calls and mobile data keep working."),
    ModeOption(Mode.SIMULATE, "Simulate", "Report the carrier chosen below, with matching cell tower details; the phone number stays hidden."),
)
private val sensorOptions = listOf(
    ModeOption(Mode.DEFAULT, "Default", "Use the sensor default from Settings (Allow unless changed)."),
    ModeOption(Mode.ALLOW, "Allow (audit only)", "Sensor data is untouched; sensor registrations are recorded in the audit log."),
    ModeOption(Mode.RESTRICT, "Restrict", "The selected sensor groups look absent: hidden from sensor lists and registration fails."),
)

@Composable
private fun LocationSection(
    loc: LocationPolicy,
    editable: Boolean,
    hooks: List<HookStatus>,
    saved: List<SavedLocation>,
    onChange: (LocationPolicy) -> Unit,
    onSavePlace: (SavedLocation) -> Unit,
    onRemovePlace: (String) -> Unit,
) {
    SettingsGroup(Category.LOCATION.label, icon = AppIcons.forCategory(Category.LOCATION), modes = listOf(loc.mode)) {
        FeatureStatus(Feature.LOCATION, hooks)
        FeatureStatus(Feature.FUSED_LOCATION, hooks, showTitle = true)
        FeatureStatus(Feature.GEOCODER, hooks, showTitle = true)
        Spacer(Modifier.height(4.dp))
        ModeSelector(locationOptions, loc.mode, editable) { m -> onChange(loc.copy(mode = m)) }
        if (loc.mode == Mode.SIMULATE) {
            Spacer(Modifier.height(8.dp))
            LocationEditor(loc, editable, saved, onChange, onSavePlace, onRemovePlace)
        }
    }
}

@Composable
private fun LocationEditor(
    loc: LocationPolicy,
    editable: Boolean,
    saved: List<SavedLocation>,
    onChange: (LocationPolicy) -> Unit,
    onSavePlace: (SavedLocation) -> Unit,
    onRemovePlace: (String) -> Unit,
) {
    var lat by rememberSaveable(loc.latitude) { mutableStateOf(loc.latitude.toString()) }
    var lon by rememberSaveable(loc.longitude) { mutableStateOf(loc.longitude.toString()) }
    var acc by rememberSaveable(loc.accuracyMeters) { mutableStateOf(loc.accuracyMeters?.toString() ?: "") }
    var alt by rememberSaveable(loc.altitudeMeters) { mutableStateOf(loc.altitudeMeters?.toString() ?: "") }
    var naming by remember { mutableStateOf(false) }

    val latV = lat.trim().toDoubleOrNull()
    val lonV = lon.trim().toDoubleOrNull()
    val accV = acc.trim().takeIf { it.isNotEmpty() }?.toFloatOrNull()
    val altV = alt.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
    val parseErrors = buildList {
        if (latV == null) add("Latitude is not a number.")
        if (lonV == null) add("Longitude is not a number.")
        if (acc.isNotBlank() && accV == null) add("Accuracy is not a number.")
        if (alt.isNotBlank() && altV == null) add("Altitude is not a number.")
    }
    val errors = parseErrors.ifEmpty { LocationSpec.validate(latV!!, lonV!!, accV, altV) }
    val dirty = latV != loc.latitude || lonV != loc.longitude || accV != loc.accuracyMeters || altV != loc.altitudeMeters

    StatusPill("Simulated location: ${fmt(loc.latitude)}, ${fmt(loc.longitude)}", Tone.WARN)
    Spacer(Modifier.height(8.dp))
    Picker("Pick a city (offline list)", listOf("" to "Choose…") + CityPresets.ALL.map { it.id to it.label }, "", editable) { id ->
        CityPresets.byId(id)?.let { c -> onChange(loc.copy(latitude = c.latitude, longitude = c.longitude, altitudeMeters = c.altitudeMeters)) }
    }
    if (saved.isNotEmpty()) {
        Text("Saved places", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        for (p in saved) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = editable) {
                    onChange(loc.copy(latitude = p.latitude, longitude = p.longitude, accuracyMeters = p.accuracyMeters, altitudeMeters = p.altitudeMeters))
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(p.label)
                    Text("${fmt(p.latitude)}, ${fmt(p.longitude)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onRemovePlace(p.id) }, enabled = editable) { Icon(Icons.Filled.Delete, contentDescription = "Delete ${p.label}") }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField("Latitude", lat, editable, Modifier.weight(1f)) { lat = it }
        NumberField("Longitude", lon, editable, Modifier.weight(1f)) { lon = it }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField("Accuracy m (opt.)", acc, editable, Modifier.weight(1f)) { acc = it }
        NumberField("Altitude m (opt.)", alt, editable, Modifier.weight(1f)) { alt = it }
    }
    for (e in errors) StatusLine(e, Tone.BAD)
    if (errors.isEmpty() && latV == 0.0 && lonV == 0.0) StatusLine("0, 0 is in the Atlantic Ocean; apps may treat it as \"no location\".", Tone.WARN)
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onChange(loc.copy(latitude = latV!!, longitude = lonV!!, accuracyMeters = accV, altitudeMeters = altV)) },
            enabled = editable && errors.isEmpty() && dirty,
        ) { Text("Use coordinates") }
        OutlinedButton(onClick = { naming = true }, enabled = editable && !dirty) { Text("Save as place") }
    }

    Spacer(Modifier.height(12.dp))
    var drift by remember(loc.jitterMeters) { mutableFloatStateOf(loc.jitterMeters) }
    Text(if (drift.roundToInt() == 0) "Natural drift: off (fixed coordinates)" else "Natural drift: within ${drift.roundToInt()} m")
    Slider(
        value = drift,
        onValueChange = { drift = it },
        valueRange = 0f..LocationSpec.MAX_JITTER_M,
        enabled = editable,
        onValueChangeFinished = { onChange(loc.copy(jitterMeters = drift.roundToInt().toFloat())) },
    )
    Hint("Each fix wanders randomly within this radius, with fluctuating accuracy and altitude, like a real receiver.")

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save place") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. Home") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    onSavePlace(SavedLocation(UUID.randomUUID().toString(), name.trim(), loc.latitude, loc.longitude, loc.accuracyMeters, loc.altitudeMeters))
                    naming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

private fun fmt(v: Double) = String.format(Locale.US, "%.5f", v)

@Composable
private fun NumberField(label: String, value: String, enabled: Boolean, modifier: Modifier, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun IdentifierSection(
    policy: AppPolicy,
    editable: Boolean,
    hooks: List<HookStatus>,
    onChange: (IdentifierPolicy) -> Unit,
    onRotate: () -> Unit,
) {
    val ids = policy.identifiers
    SettingsGroup("Device identifiers", icon = AppIcons.forCategory(Category.IDENTIFIERS), modes = listOf(ids.androidId, ids.deviceInfo)) {
        Text("Android ID", style = MaterialTheme.typography.titleSmall)
        FeatureStatus(Feature.ANDROID_ID, hooks)
        ModeSelector(androidIdOptions, ids.androidId, editable) { m -> onChange(ids.copy(androidId = m)) }
        if (ids.androidId == Mode.SIMULATE) {
            val preview = if (SyntheticIds.isValidSeed(ids.seed)) SyntheticIds.androidId(policy.packageName, ids.seed) else "(no identity seed yet)"
            KeyValue("App will read", preview)
            TextButton(onClick = onRotate, enabled = editable) { Text("Rotate identity (new stable value)") }
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Device model & manufacturer", style = MaterialTheme.typography.titleSmall)
        FeatureStatus(Feature.DEVICE_INFO, hooks)
        ModeSelector(deviceInfoOptions, ids.deviceInfo, editable) { m -> onChange(ids.copy(deviceInfo = m)) }
        if (ids.deviceInfo == Mode.SIMULATE) {
            Picker("Device profile", DeviceProfiles.ALL.map { it.id to "${it.label}  ·  ${it.model}" }, ids.deviceProfile, editable) { id ->
                onChange(ids.copy(deviceProfile = id))
            }
            SwitchRow(
                "Full build profile",
                "Also report the profile's build id, fingerprint, hardware, board and SoC, in Build, system properties and the WebView user agent.",
                ids.fullBuildProfile, editable,
            ) { onChange(ids.copy(fullBuildProfile = it)) }
            val selected = DeviceProfiles.byId(ids.deviceProfile)
            if (selected != null) {
                Spacer(Modifier.height(6.dp))
                KeyValue("MANUFACTURER", selected.manufacturer)
                KeyValue("BRAND", selected.brand)
                KeyValue("MODEL", selected.model)
                KeyValue("DEVICE", selected.device)
                KeyValue("PRODUCT", selected.product)
                if (ids.fullBuildProfile) {
                    KeyValue("FINGERPRINT", selected.fingerprint(android.os.Build.VERSION.RELEASE))
                    KeyValue("HARDWARE / BOARD", "${selected.hardware} / ${selected.board}")
                    KeyValue("SOC", "${selected.socManufacturer} ${selected.socModel}")
                }
            }
        }
    }
}
