package io.github.imkamaran.appguard.policy

/**
 * Build-time knowledge of what each feature does. The UI combines this with runtime hook status
 * reported by hooked processes; neither alone is shown as "working".
 */
enum class Implementation {
    /** Hooks exist and enforcement was checked against a probe app on a real runtime. */
    VERIFIED,
    /** Hooks exist but enforcement has not been checked on a device yet. */
    UNVERIFIED,
    /** No hooks in this build; the UI control is disabled. */
    NOT_IMPLEMENTED,
}

/** Probe-app verification environment; see docs/VERIFICATION.md. */
private const val VERIFIED_ON = "Android 14 (API 34) x86_64 emulator, Vector 2.2 (Xposed API 102), probe app"

enum class Feature(
    val category: Category,
    val title: String,
    val implementation: Implementation,
    /** Where the change is made in the target process. */
    val interceptionPoints: List<String>,
    val limitations: List<String>,
    /** Where verification was done, when [implementation] is VERIFIED. */
    val verifiedOn: String = "",
) {
    ANDROID_ID(
        Category.IDENTIFIERS,
        "Android ID",
        Implementation.VERIFIED,
        listOf(
            "Settings.Secure.getString(ContentResolver, \"android_id\")",
            "Settings.Secure.getStringForUser (hidden API reached by reflection, and by Settings.System for moved keys)",
            "ContentResolver/ContentProviderClient.query on content://settings/secure for android_id",
            "ContentResolver/ContentProviderClient.call(\"GET_secure\", \"android_id\")",
        ),
        listOf(
            "Native code and direct binder transactions to the settings provider see the real value.",
            "Android 8+ already scopes ANDROID_ID per signing key and user; this replaces that already-scoped value.",
        ),
        VERIFIED_ON,
    ),
    DEVICE_INFO(
        Category.IDENTIFIERS,
        "Device model & manufacturer",
        Implementation.VERIFIED,
        listOf(
            "android.os.Build.MANUFACTURER, BRAND, MODEL, DEVICE, PRODUCT static fields (set at process start)",
            "Full build profile: Build.ID, DISPLAY, FINGERPRINT, HARDWARE, BOARD, TYPE, TAGS, SOC_MANUFACTURER, SOC_MODEL and Build.VERSION.INCREMENTAL",
            "Full build profile: android.os.SystemProperties.get for ro.product.*, ro.build.*, ro.hardware and partition variants",
            "Full build profile: WebSettings.getDefaultUserAgent, WebSettings.getUserAgentString and the http.agent system property",
        ),
        listOf(
            "The fingerprint uses the device's real Android version so it always matches Build.VERSION.SDK_INT.",
            "Native __system_property_get, /proc, getprop and Build.SUPPORTED_ABIS still report the real device.",
            "Changes apply when the app process starts; restart the app after editing.",
            "Server-side fingerprinting (TLS, Play Integrity, IP) is not affected.",
        ),
        VERIFIED_ON,
    ),
    ADVERTISING_ID(
        Category.ADVERTISING,
        "Advertising ID & App Set ID",
        Implementation.VERIFIED,
        listOf(
            "bindService to the Google advertising ID service: answered in-process with a local binder (covers AdvertisingIdClient and SDKs that bind the service themselves)",
            "com.google.android.gms.appset.AppSetIdInfo.getId (looked up by name in the app)",
        ),
        listOf(
            "Restrict returns the zeroed ID 00000000-0000-0000-0000-000000000000 with \"limit ad tracking\" on, which is what Android reports after the user deletes the ID.",
            "Simulate returns a stable random-looking UUID derived from this app's identity seed; rotating the identity changes it.",
            "App Set ID is only replaced when the app keeps the Play services class name (not obfuscated by its build).",
            "Firebase installation IDs, vendor IDs and server-side identifiers are not affected.",
        ),
        VERIFIED_ON,
    ),
    LOCALE(
        Category.ENVIRONMENT,
        "Locale & time zone",
        Implementation.VERIFIED,
        listOf(
            "Locale.setDefault (all categories), LocaleList.setDefault and TimeZone.setDefault at process start",
            "Framework resets of those defaults (configuration and time zone changes) are ignored while the policy applies",
            "SystemProperties persist.sys.timezone, persist.sys.locale and ro.product.locale",
        ),
        listOf(
            "With \"match carrier\" on and Phone & SIM simulated, the carrier's country decides the language and time zone.",
            "The app's resources and UI language are unchanged: Resources.getConfiguration() still lists the system languages.",
            "The clock (System.currentTimeMillis) is unchanged; only how local time is presented differs.",
            "Changes apply when the app process starts; restart the app after editing.",
        ),
        VERIFIED_ON,
    ),
    APP_LIST(
        Category.APPS,
        "Installed app list",
        Implementation.VERIFIED,
        listOf(
            "PackageManager.getInstalledPackages / getInstalledApplications (all overloads)",
            "PackageManager.queryIntentActivities / Services / BroadcastReceivers / ContentProviders, resolveActivity",
            "PackageManager.getPackageInfo / getApplicationInfo / getLaunchIntentForPackage for a hidden package (NameNotFoundException / null)",
        ),
        listOf(
            "Hidden: apps the user installed (not system apps), except this app and the packages you allow.",
            "Android 11+ package visibility already limits what most apps can list; this hides what remains.",
            "Probing by binder (bindService, content providers, intents to a known component) and native file access are not filtered.",
        ),
        VERIFIED_ON,
    ),
    CAMERA(
        Category.MEDIA,
        "Camera",
        Implementation.VERIFIED,
        listOf(
            "CameraManager.getCameraIdList (empty) and openCamera (CameraAccessException CAMERA_DISABLED)",
            "Legacy android.hardware.Camera.getNumberOfCameras (0) and open (RuntimeException)",
            "MediaRecorder with the legacy camera video source (prepare fails)",
        ),
        listOf(
            "Allow is audit only: camera opens are recorded, nothing is changed.",
            "Restrict looks like a device without cameras; the system camera app and intents that hand off to it are not affected.",
            "Native NDK camera (ACameraManager) is not affected.",
        ),
        VERIFIED_ON,
    ),
    MICROPHONE(
        Category.MEDIA,
        "Microphone",
        Implementation.VERIFIED,
        listOf(
            "AudioRecord.startRecording / read (all overloads)",
            "MediaRecorder.setAudioSource / prepare",
        ),
        listOf(
            "Allow is audit only: recordings are logged, audio is untouched.",
            "Restrict never starts the recording: AudioRecord.read returns silence at the real-time rate, as with Android's microphone privacy toggle; MediaRecorder.prepare fails with an IOException.",
            "Native AAudio/OpenSL ES capture and SpeechRecognizer (recorded by another app) are not affected.",
        ),
        VERIFIED_ON,
    ),
    MEDIA_STORE(
        Category.MEDIA,
        "Photos, videos & audio",
        Implementation.VERIFIED,
        listOf("ContentResolver.query and ContentProviderClient.query on content://media/<volume>/images|video|audio (and file/downloads when all types are restricted)"),
        listOf(
            "Restricted queries return an empty cursor with the requested columns; nothing is deleted and the permission is not revoked.",
            "The system photo picker (user-chosen items), direct file paths and opening a known content URI are not affected.",
            "Photo metadata (EXIF GPS) in files the app can still open is not stripped.",
        ),
        VERIFIED_ON,
    ),
    LOCATION(
        Category.LOCATION,
        "Location (LocationManager)",
        Implementation.VERIFIED,
        listOf(
            "LocationManager.getLastKnownLocation",
            "LocationManager.getCurrentLocation (API 30+)",
            "LocationManager.requestLocationUpdates with a LocationListener or PendingIntent",
            "LocationManager.removeUpdates",
            "LocationManager.requestSingleUpdate (hooked; not exercised by the probe app)",
        ),
        listOf(
            "Google Play services location is covered separately (see the Play services entry).",
            "GNSS status/measurements, NMEA, Wi-Fi/cell scans and IP geolocation can still reveal position.",
            "Native code and other processes are not affected. Emergency location (system services) is never touched.",
            "Simulation does not mark fixes as mock; Restrict delivers no fixes instead of an error.",
            "Optional drift moves each fix in a bounded random walk with fluctuating accuracy and altitude.",
        ),
        VERIFIED_ON,
    ),
    FUSED_LOCATION(
        Category.LOCATION,
        "Location (Google Play services)",
        Implementation.VERIFIED,
        listOf(
            "android.location.Location parcel unmarshalling (Location.CREATOR): every fix Play services delivers to the app (getLastLocation, getCurrentLocation, LocationResult) is rewritten in Simulate",
            "bindService to Play services' location manager service: refused in Restrict, so FusedLocationProviderClient tasks fail as if location were unavailable",
        ),
        listOf(
            "Simulate keeps Play services' timing but replaces coordinates, accuracy, altitude, bearing, speed and extras.",
            "Play services itself still computes the real position (and the system location indicator still shows); only the app's copy is replaced.",
            "Restrict makes FusedLocationProviderClient calls fail with ApiException API_UNAVAILABLE (17); apps usually treat that as \"location unavailable\".",
        ),
        VERIFIED_ON,
    ),
    GEOCODER(
        Category.LOCATION,
        "Geocoder lookups",
        Implementation.VERIFIED,
        listOf("Geocoder.getFromLocation / getFromLocationName (all overloads, including the API 33 listener variants)"),
        listOf(
            "Restrict returns no addresses. Allow and Simulate record the lookups.",
            "Simulate answers reverse lookups of coordinates more than 2 km from the simulated position with the address of the simulated position, so leaked real coordinates do not resolve to the real address.",
            "Lookups through web APIs (Google Maps geocoding over HTTP) are not affected.",
        ),
        VERIFIED_ON,
    ),
    CLIPBOARD(
        Category.CLIPBOARD,
        "Clipboard reads",
        Implementation.VERIFIED,
        listOf(
            "ClipboardManager.getPrimaryClip / getPrimaryClipDescription / getText (read side only)",
            "ClipboardManager.hasPrimaryClip / hasText",
        ),
        listOf(
            "Writes (setPrimaryClip/setText) are never affected.",
            "Restrict answers in the app process, so the system never sends the clip and shows no paste notice.",
            "Paste through the keyboard or a text field's context menu is performed by the system and the IME, not the app's ClipboardManager calls, and still works.",
            "Clipboard contents are never written to the audit log.",
        ),
        VERIFIED_ON,
    ),
    SENSORS(
        Category.SENSORS,
        "Sensors",
        Implementation.VERIFIED,
        listOf(
            "SensorManager.getSensorList / getDefaultSensor (restricted types removed)",
            "SensorManager.registerListener / requestTriggerSensor (restricted types refused, returns false)",
        ),
        listOf(
            "Allow is audit only: registrations are logged, sensor data is never changed.",
            "The legacy SensorListener API (bitmask overloads, deprecated since API 3) is logged but not filtered.",
            "Native ASensorManager (NDK), WebView/JavaScript device-motion events and other processes are not affected.",
            "Sensor objects obtained before a policy change are still refused at registration.",
        ),
        VERIFIED_ON,
    ),
    NETWORK(
        Category.NETWORK,
        "Wi-Fi network identity",
        Implementation.VERIFIED,
        listOf(
            "WifiInfo.getSSID / getBSSID / getMacAddress / getIpAddress (covers WifiManager.getConnectionInfo and NetworkCapabilities.getTransportInfo)",
            "WifiManager.getScanResults (nearby networks)",
            "NetworkInterface.getHardwareAddress (hooked; the verification emulator exposes no interfaces to apps)",
        ),
        listOf(
            "Restrict reports what Android shows apps without location permission: \"<unknown ssid>\", BSSID 02:00:00:00:00:00, no scan results.",
            "Simulate reports a stable synthetic router name and BSSID from the identity seed; nearby-network scans are empty, the IP address is unchanged.",
            "Connectivity itself is never changed. The public IP address, DNS and server-side checks are not affected.",
            "Native code (ioctl/netlink) and WifiManager callbacks that deliver ScanResult objects directly are not filtered.",
        ),
        VERIFIED_ON,
    ),
    CONTACTS(
        Category.CONTACTS,
        "Contacts, call log & calendar",
        Implementation.VERIFIED,
        listOf("ContentResolver.query for the contacts, call log and calendar providers (all overloads)"),
        listOf(
            "Restricted queries return an empty cursor with the requested columns, as if there were no entries; the permission is not revoked.",
            "ContentProviderClient.query (acquireContentProviderClient) is answered the same way.",
            "Writes (insert/update/delete) and the system contact picker are not affected.",
            "Data the app copied earlier, or receives from a server, is not affected.",
        ),
        VERIFIED_ON,
    ),
    TELEPHONY(
        Category.TELEPHONY,
        "Phone & SIM info",
        Implementation.VERIFIED,
        listOf(
            "TelephonyManager: SIM/network operator, operator name and country, phone number, GID1, carrier id",
            "SubscriptionManager.getActiveSubscriptionInfoList / getActiveSubscriptionInfo / ForSimSlotIndex",
            "ServiceState.getOperatorNumeric / getOperatorAlphaLong / getOperatorAlphaShort (covers getServiceState and TelephonyCallback/PhoneStateListener deliveries)",
            "CellIdentityLte/Gsm/Wcdma/Nr/Tdscdma getMcc, getMnc, getMccString, getMncString and operator name (covers getAllCellInfo and NetworkRegistrationInfo)",
            "Cell tower details: TAC/LAC, CI/ECI/NCI/CID, PCI/PSC/BSIC/CPID and EARFCN/NRARFCN/UARFCN/ARFCN; CDMA base station ids and coordinates; GsmCellLocation",
        ),
        listOf(
            "Restrict looks like no SIM: empty operator and country, no phone number, no subscriptions, and no MCC/MNC in ServiceState or the serving cell. SIM state, calls and data still work.",
            "Simulate reports the chosen carrier's MCC/MNC, name and country on every path, including ServiceState and the serving cell; the phone number stays hidden.",
            "Subscription lists (SubscriptionManager) are empty in both modes, since each record carries the real carrier and number.",
            "IMEI, IMSI and SIM serial are already blocked for normal apps since Android 10 and are not hooked.",
            "Restrict reports cell tower details as unavailable; Simulate reports stable synthetic values in valid ranges (frequencies from bands used in the carrier's country), so tower databases cannot locate the real cell.",
            "Country can still be inferred from the IP address or location; combine with Locale & time zone and Location.",
            "The radio technology, signal strength and CellIdentity.toString() still describe the real network.",
        ),
        VERIFIED_ON,
    ),
    CRASH_GUARD(
        Category.SYSTEM,
        "Crash-loop protection",
        Implementation.VERIFIED,
        listOf("Default uncaught-exception handler of the app process (chained, never replaced)"),
        listOf(
            "After 3 consecutive crashes within 60 s of start-up, the app's policy is suspended until it is saved again.",
            "Native crashes and ANRs are not counted.",
            "Stores a small counter file in the app's own no_backup directory.",
        ),
        VERIFIED_ON,
    ),
    ;

    companion object {
        fun forCategory(category: Category): List<Feature> = entries.filter { it.category == category }

        /** Stable ids hooked processes use when reporting install status. */
        fun byId(id: String): Feature? = entries.firstOrNull { it.name == id }
    }
}
