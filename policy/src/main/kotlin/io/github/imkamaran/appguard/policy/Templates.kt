package io.github.imkamaran.appguard.policy

import kotlinx.serialization.Serializable

/**
 * A reusable set of policy choices. Templates carry modes and the audit switch only; per-app values
 * (identity seed, coordinates, device and carrier profiles, locale) are never copied into or out of
 * a template. A Simulate mode in a template therefore simulates with each app's own seed and
 * profiles, so applying one template to many apps still gives every app a distinct identity.
 * Location is the exception: its Simulate needs per-app coordinates, so templates cannot carry it.
 */
@Serializable
data class PolicyTemplate(
    val id: String,
    val name: String,
    /** DEFAULT, ALLOW or RESTRICT. */
    val location: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW or RESTRICT. */
    val clipboard: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW (audit only) or RESTRICT. */
    val sensors: Mode = Mode.DEFAULT,
    val sensorGroups: Set<String> = SensorGroups.DEFAULT_RESTRICTED,
    /** DEFAULT, ALLOW, RESTRICT or SIMULATE. */
    val network: Mode = Mode.DEFAULT,
    val contacts: Mode = Mode.DEFAULT,
    val contactSources: Set<String> = ContactSources.DEFAULT_RESTRICTED,
    /** DEFAULT, ALLOW, RESTRICT or SIMULATE. */
    val telephony: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW or SIMULATE. */
    val androidId: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW or SIMULATE. */
    val deviceInfo: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW, RESTRICT or SIMULATE. */
    val advertising: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW or SIMULATE. */
    val locale: Mode = Mode.DEFAULT,
    /** DEFAULT, ALLOW or RESTRICT. */
    val appList: Mode = Mode.DEFAULT,
    val camera: Mode = Mode.DEFAULT,
    val microphone: Mode = Mode.DEFAULT,
    val mediaStore: Mode = Mode.DEFAULT,
    val mediaSources: Set<String> = MediaSources.DEFAULT_RESTRICTED,
    val auditEnabled: Boolean = true,
    val builtIn: Boolean = false,
)

object Templates {
    private val RESTRICT_MODES = setOf(Mode.DEFAULT, Mode.ALLOW, Mode.RESTRICT)
    private val SIMULATE_ONLY_MODES = setOf(Mode.DEFAULT, Mode.ALLOW, Mode.SIMULATE)
    private val ALL_MODES = setOf(Mode.DEFAULT, Mode.ALLOW, Mode.RESTRICT, Mode.SIMULATE)
    const val MAX_NAME = 40
    const val MAX_USER_TEMPLATES = 50

    val BUILT_IN: List<PolicyTemplate> = listOf(
        PolicyTemplate(
            id = "builtin.strict", name = "Strict",
            location = Mode.RESTRICT, clipboard = Mode.RESTRICT, sensors = Mode.RESTRICT,
            sensorGroups = setOf("motion", "compass"),
            network = Mode.RESTRICT, contacts = Mode.RESTRICT, telephony = Mode.RESTRICT,
            advertising = Mode.RESTRICT, appList = Mode.RESTRICT,
            camera = Mode.RESTRICT, microphone = Mode.RESTRICT, mediaStore = Mode.RESTRICT,
            builtIn = true,
        ),
        PolicyTemplate(
            id = "builtin.personal", name = "Personal data guard",
            clipboard = Mode.RESTRICT, contacts = Mode.RESTRICT, mediaStore = Mode.RESTRICT, builtIn = true,
        ),
        PolicyTemplate(
            id = "builtin.antitrack", name = "Anti-tracking",
            location = Mode.RESTRICT, network = Mode.RESTRICT, telephony = Mode.RESTRICT,
            advertising = Mode.RESTRICT, appList = Mode.RESTRICT, builtIn = true,
        ),
        PolicyTemplate(
            id = "builtin.disguise", name = "Disguise (simulated identity)",
            network = Mode.SIMULATE, telephony = Mode.SIMULATE, androidId = Mode.SIMULATE,
            deviceInfo = Mode.SIMULATE, advertising = Mode.SIMULATE, locale = Mode.SIMULATE,
            appList = Mode.RESTRICT, builtIn = true,
        ),
        PolicyTemplate(
            id = "builtin.clipboard", name = "Clipboard guard",
            clipboard = Mode.RESTRICT, builtIn = true,
        ),
        PolicyTemplate(
            id = "builtin.audit", name = "Audit only",
            location = Mode.ALLOW, clipboard = Mode.ALLOW, sensors = Mode.ALLOW,
            network = Mode.ALLOW, contacts = Mode.ALLOW, telephony = Mode.ALLOW,
            advertising = Mode.ALLOW, appList = Mode.ALLOW,
            camera = Mode.ALLOW, microphone = Mode.ALLOW, mediaStore = Mode.ALLOW, builtIn = true,
        ),
    )

    fun all(user: List<PolicyTemplate>): List<PolicyTemplate> = BUILT_IN + user

    fun byId(user: List<PolicyTemplate>, id: String): PolicyTemplate? = all(user).firstOrNull { it.id == id }

    /** Captures [policy]'s choices. Modes a template cannot hold become DEFAULT. */
    fun fromPolicy(id: String, name: String, policy: AppPolicy): PolicyTemplate = sanitize(
        PolicyTemplate(
            id = id,
            name = name,
            location = policy.location.mode,
            clipboard = policy.clipboard.mode,
            sensors = policy.sensors.mode,
            sensorGroups = policy.sensors.restrictedGroups,
            network = policy.network.mode,
            contacts = policy.contacts.mode,
            contactSources = policy.contacts.restrictedSources,
            telephony = policy.telephony.mode,
            androidId = policy.identifiers.androidId,
            deviceInfo = policy.identifiers.deviceInfo,
            advertising = policy.identifiers.advertisingId,
            locale = policy.locale.mode,
            appList = policy.appList.mode,
            camera = policy.media.cameraMode,
            microphone = policy.media.micMode,
            mediaStore = policy.media.mediaStoreMode,
            mediaSources = policy.media.restrictedMediaSources,
            auditEnabled = policy.auditEnabled,
        ),
    )

    /**
     * Applies [template] to [existing] and enables the policy. Everything a template does not
     * describe (seed, coordinates, device/carrier profile, locale values, allowed apps) is kept.
     */
    fun apply(template: PolicyTemplate, existing: AppPolicy): AppPolicy {
        val t = sanitize(template)
        return existing.copy(
            enabled = true,
            location = existing.location.copy(mode = t.location),
            clipboard = existing.clipboard.copy(mode = t.clipboard),
            sensors = SensorPolicy(mode = t.sensors, restrictedGroups = t.sensorGroups),
            network = existing.network.copy(mode = t.network),
            contacts = ContactsPolicy(mode = t.contacts, restrictedSources = t.contactSources),
            telephony = existing.telephony.copy(mode = t.telephony),
            identifiers = existing.identifiers.copy(androidId = t.androidId, deviceInfo = t.deviceInfo, advertisingId = t.advertising),
            locale = existing.locale.copy(mode = t.locale),
            appList = existing.appList.copy(mode = t.appList),
            media = existing.media.copy(
                cameraMode = t.camera,
                micMode = t.microphone,
                mediaStoreMode = t.mediaStore,
                restrictedMediaSources = t.mediaSources,
            ),
            auditEnabled = t.auditEnabled,
        )
    }

    fun sanitize(t: PolicyTemplate): PolicyTemplate = t.copy(
        name = t.name.trim().take(MAX_NAME).ifEmpty { "Template" },
        location = t.location.within(RESTRICT_MODES),
        clipboard = t.clipboard.within(RESTRICT_MODES),
        sensors = t.sensors.within(RESTRICT_MODES),
        sensorGroups = t.sensorGroups.filter { SensorGroups.byId(it) != null }.toSet(),
        network = t.network.within(ALL_MODES),
        contacts = t.contacts.within(RESTRICT_MODES),
        contactSources = t.contactSources.filter { ContactSources.byId(it) != null }.toSet(),
        telephony = t.telephony.within(ALL_MODES),
        androidId = t.androidId.within(SIMULATE_ONLY_MODES),
        deviceInfo = t.deviceInfo.within(SIMULATE_ONLY_MODES),
        advertising = t.advertising.within(ALL_MODES),
        locale = t.locale.within(SIMULATE_ONLY_MODES),
        appList = t.appList.within(RESTRICT_MODES),
        camera = t.camera.within(RESTRICT_MODES),
        microphone = t.microphone.within(RESTRICT_MODES),
        mediaStore = t.mediaStore.within(RESTRICT_MODES),
        mediaSources = t.mediaSources.filter { MediaSources.byId(it) != null }.toSet(),
        builtIn = false,
    ).let { if (t.builtIn && BUILT_IN.any { b -> b.id == t.id }) it.copy(builtIn = true) else it }

    private fun Mode.within(allowed: Set<Mode>): Mode = takeIf { it in allowed } ?: Mode.DEFAULT
}

object PolicyClone {
    /**
     * Copies every setting of [source] to [targetPackage]. The copy gets [newSeed] instead of the
     * source's seed, so the two apps never share a synthetic identity; the allow-list for installed
     * apps drops the target itself, which is always visible to itself anyway.
     */
    fun clone(source: AppPolicy, targetPackage: String, newSeed: String): AppPolicy = source.copy(
        packageName = targetPackage,
        identifiers = source.identifiers.copy(seed = newSeed),
        appList = source.appList.copy(allowedPackages = source.appList.allowedPackages - targetPackage),
        updatedAt = 0L,
        startupChangedAt = 0L,
    )
}
