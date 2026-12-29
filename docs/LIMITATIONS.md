# Known limitations and unsupported APIs

AppGuard runs inside the target app's process and changes what selected Java framework APIs return
there. Anything that does not go through those methods in that process is not affected.

## General

- **Process-local only.** Native code (JNI, `libc`, direct binder transactions), other processes the app talks to (Play services, system services, its own `:remote` processes in scope or not), and servers are unaffected.
- **Requires scope.** A policy only applies if the app is also in AppGuard's scope. The policy editor shows the scope state and can ask the framework to add or remove the app (libxposed `requestScope` / `removeScope`); the framework asks you to confirm.
- **Start-up evaluation.** Hooks are installed only if the app has an enabled policy when its process starts. After enabling a policy for the first time, restart the app.
- **Detectability.** Hooking frameworks and AppGuard's presence can be detected by determined apps. Audit delivery makes AppGuard visible to apps with an enabled policy (see the package visibility note below); with *Installed apps → Restrict* AppGuard is hidden from the app's package queries, but not from that grant. AppGuard is a privacy tool, not an anti-detection tool.
- **Package visibility side effect.** To deliver audit events, AppGuard grants each app with an enabled policy a read URI permission on its audit provider. That makes the AppGuard package visible to those apps. The provider returns no data to queries and only accepts audit events for the caller's own package.

## Android ID

- Hooked: `Settings.Secure.getString(ContentResolver, "android_id")`, the hidden `Settings.Secure.getStringForUser` (reached by reflection, and by `Settings.System` for keys moved to Secure), `ContentResolver`/`ContentProviderClient.query` on `content://settings/secure` for `android_id`, and `call("GET_secure", "android_id")` on both.
- Not covered: native reads and direct binder transactions to the settings provider.
- Android 8+ already gives each signing key and user a distinct ANDROID_ID; simulation replaces this already-scoped value with a stable synthetic one derived from a per-app seed. "Rotate identity" changes it.
- Restrict is not offered: there is no meaningful "no ID" response apps expect.

## Advertising ID & App Set ID

- The advertising ID is answered at `bindService` for `com.google.android.gms.ads.identifier.service.START`: the connection receives a local binder that speaks the advertising ID service protocol, so the real service is never asked. This covers `AdvertisingIdClient` and SDKs that bind the service themselves.
- Restrict returns `00000000-0000-0000-0000-000000000000` with "limit ad tracking" on; Simulate returns a stable UUID derived from the identity seed.
- The App Set ID is replaced in `com.google.android.gms.appset.AppSetIdInfo.getId`, looked up by name. If the app's build renamed that class (R8 obfuscation), the real App Set ID passes through; the hook status then says `AppSetIdInfo.getId=not in app`.
- Not covered: Firebase installation IDs, vendor IDs (`getId` of other SDKs), and server-side identifiers.

## Device info

- Always (Simulate): `Build.MANUFACTURER`, `BRAND`, `MODEL`, `DEVICE`, `PRODUCT`, set once when the process starts.
- Full build profile: also `Build.ID`, `DISPLAY`, `FINGERPRINT`, `HARDWARE`, `BOARD`, `TYPE`, `TAGS`, `SOC_MANUFACTURER`, `SOC_MODEL`, `Build.VERSION.INCREMENTAL`; `android.os.SystemProperties.get` for `ro.product.*` (including the system/vendor/odm/product/system_ext variants), `ro.build.*`, `ro.hardware`, `ro.soc.*`; `WebSettings.getDefaultUserAgent`, `WebSettings.getUserAgentString` and the `http.agent` system property.
- The fingerprint embeds the device's real Android version, so it never contradicts `Build.VERSION.SDK_INT`/`RELEASE`. `SECURITY_PATCH`, `SUPPORTED_ABIS` (an x86 emulator stays x86) and `ro.kernel.qemu`-style emulator properties are not changed.
- Not covered: native `__system_property_get`, `getprop`, `/proc`, GPU/CPU strings, and server-side fingerprinting (TLS, Play Integrity).

## Locale & time zone

- Applied at process start: `Locale.setDefault` (all categories), `LocaleList.setDefault`, `TimeZone.setDefault`, plus `persist.sys.timezone`, `persist.sys.locale` and `ro.product.locale` through the SystemProperties hook. `java.time` and ICU follow the Java defaults.
- The framework re-applies the system values on configuration and time-zone changes; those resets are ignored while the policy applies. An app's own `Locale.setDefault` (in-app language pickers) still works.
- With "match carrier" on and Phone & SIM simulated, the carrier's country decides the values.
- Not covered: `Resources.getConfiguration().getLocales()` (the app's UI language stays the system's), the time-zone offset seen by native code, and the clock itself.

## Location

- `LocationManager`: `getLastKnownLocation`, `getCurrentLocation` (API 30+), `requestLocationUpdates` and `requestSingleUpdate` (LocationListener / PendingIntent forms), and `removeUpdates`.
- Google Play services (`FusedLocationProviderClient`): Simulate rewrites every `android.location.Location` the app unmarshals (`Location.CREATOR.createFromParcel`), which is how Play services fixes arrive (`getLastLocation`, `getCurrentLocation`, `LocationResult`). Play services still computes the real position in its own process and the status-bar location indicator still shows. Restrict refuses the binding to Play services' location service, so its tasks fail with `ApiException` 17 (`API_UNAVAILABLE`).
- Geocoder: Restrict returns no addresses. In Simulate, a reverse lookup more than 2 km from the simulated position is redirected to the simulated position.
- Optional natural drift moves each synthetic fix in a bounded random walk (up to 200 m) with fluctuating accuracy and altitude. Route (GPX) playback is not implemented.
- Not covered: GNSS status/measurements/NMEA listeners, Wi-Fi and cell scan results, IP geolocation, web geocoding APIs, and photo EXIF data.
- Simulated fixes are not flagged as mock (`isMock() == false`). LocationManager Restrict delivers nothing; it does not raise an error or report the provider as disabled.
- Simulation never changes system location settings or the device's real location. System services (emergency location, `com.android.phone`, `system_server`) are on a hard-coded never-hook list.

## Installed apps

- Restrict filters `ApplicationPackageManager` results: `getInstalledPackages`/`Applications`, `queryIntentActivities`/`Services`/`BroadcastReceivers`/`ContentProviders`, `queryIntentActivityOptions`, `getPackagesForUid`, `resolveActivity`/`resolveService`. Lookups of a hidden package (`getPackageInfo`, `getApplicationInfo`, `getPackageUid`, `getInstallSourceInfo`) throw `NameNotFoundException`, and launch intents are null.
- Hidden: user-installed apps (not system or updated-system apps), except the app itself and the packages listed as visible in its policy. AppGuard itself is hidden.
- Not covered: probing by binder (binding a service or querying a provider of a known package), intents sent to a known component, and native file access.

## Camera & microphone

- Allow is audit only: camera opens and recording starts are logged whenever auditing is on for the app.
- Camera Restrict: `CameraManager.getCameraIdList` is empty, `openCamera` throws `CameraAccessException(CAMERA_DISABLED)`, legacy `Camera.getNumberOfCameras` is 0 and `Camera.open` fails; `MediaRecorder` with the legacy camera source fails to prepare.
- Microphone Restrict: `AudioRecord.startRecording` never reaches the system, `read` returns silence paced at the real-time rate (like Android's microphone privacy toggle), and `MediaRecorder` with an audio source fails to prepare with `IOException`.
- Not covered: native capture (AAudio, OpenSL ES, NDK camera), speech recognition performed by another app, and intents that hand off to the camera app.

## Photos, videos & audio (MediaStore)

- Restrict answers `ContentResolver.query` and `ContentProviderClient.query` on `content://media/<volume>/images|video|audio` with an empty cursor that keeps the requested columns. The mixed `file` and `downloads` collections are hidden only when all three types are restricted.
- Not covered: the system photo picker (items the user picks), direct file paths, opening a URI the app already knows, and EXIF metadata in files the app can still open.

## Clipboard

- Hooked (read side only): `ClipboardManager.getPrimaryClip`, `getPrimaryClipDescription`, `getText`, `hasPrimaryClip`, `hasText`. Restrict makes the app see an empty clipboard.
- Never affected: writes (`setPrimaryClip`, `setText`, `clearPrimaryClip`). Pasting through the keyboard or a text field's context menu is done by the system and the IME, so it keeps working.
- Not covered: native code, and a `ClipboardManager` binder used directly through hidden APIs.
- Android 10+ independently blocks clipboard reads by apps that are not in the foreground with focus.
- Clipboard contents are never inspected or logged.

## Sensors

- Allow is **audit only**: registrations are logged when auditing is on, and data is never changed.
- Restrict hides the selected groups. They are removed from `getSensorList`, `getDefaultSensor` returns null, and `registerListener`/`requestTriggerSensor` return `false` (also for `Sensor` objects obtained earlier).
- Not covered: the NDK `ASensorManager`, WebView/JavaScript `devicemotion`/`deviceorientation` events, `getDynamicSensorList`, and the deprecated `SensorListener` bitmask API (logged, not filtered).
- No sensor-data simulation is offered.

## Wi-Fi network identity

- Restrict reports what Android shows apps without location permission: SSID `<unknown ssid>`, BSSID and MAC `02:00:00:00:00:00`, IP `0`, and no scan results.
- Simulate reports a stable, made-up router name and BSSID derived from the app's identity seed (rotating the identity changes them). Values Android has already redacted, such as `NetworkCapabilities` copies without location info, stay redacted, so the spoofing is not given away. Scans are empty and the IP address is unchanged.
- Connectivity is never changed. The public IP, DNS, native code (ioctl/netlink) and scan-result callbacks are not covered.
- `NetworkInterface.getHardwareAddress` is hooked, but the verification emulator exposes no interfaces to apps, so that path is unverified.

## Contacts, call log & calendar

- Restrict answers `ContentResolver.query` and `ContentProviderClient.query` for the selected providers (`com.android.contacts`, `contacts`, `call_log`, `com.android.calendar`) with an empty cursor. Requested columns are kept so column lookups still work. Without a projection, the real query runs, only its column names are kept, and the cursor is closed before any row is read.
- The runtime permission is not revoked. Writes, the system contact picker, and data the app copied earlier are not affected.
- An app without the permission gets an empty result instead of a `SecurityException` while Restrict is on.

## Phone & SIM info

- Hooked: the TelephonyManager operator, operator-name, country, phone-number, GID1 and carrier-id getters; the SubscriptionManager subscription queries; the ServiceState operator getters; the MCC/MNC and operator-name getters of CellIdentityLte/Gsm/Wcdma/Nr/Tdscdma; and the serving-cell details below.
- Cell details: TAC/LAC, CI/ECI/NCI/CID, PCI/PSC/BSIC/CPID and EARFCN/NRARFCN/UARFCN/ARFCN of every CellIdentity type, CDMA base-station ids and coordinates, and the deprecated `GsmCellLocation`/`CdmaCellLocation`. Restrict reports them as unavailable; Simulate reports stable values derived from the identity seed, in valid ranges and on bands the simulated carrier's country uses. CDMA coordinates are unavailable in both modes.
- ServiceState and CellIdentity are parcelable value objects the framework builds in the app process, so they are intercepted wherever the app obtains them: getServiceState, getAllCellInfo, NetworkRegistrationInfo and TelephonyCallback/PhoneStateListener callbacks.
- Restrict looks like no SIM is inserted: empty operator, operator name and country, no phone number or GID1, unknown carrier id, no active subscriptions, and no MCC/MNC or cell details. SIM state, calls and mobile data are untouched.
- Simulate reports one of the built-in carrier profiles (MCC/MNC, name, country) on every path. The phone number stays hidden and the subscription list is empty, since each record carries the real carrier and number.
- Not covered: the SIM state, the radio technology, signal strengths, `CellIdentity.toString()`/`getGlobalCellId()`, and native or binder-level reads in the phone process.

## Crash-loop protection

- Only uncaught Java exceptions within 60 s of start-up count. Native crashes and ANRs do not.
- The policy is suspended after 3 consecutive early crashes, whatever the cause, including bugs in the app itself. Saving the policy again re-arms it.
- The counter is a small file in the app's own `no_backup` directory, readable by that app.

## Companion app

- **New apps** are detected by first-install time at AppGuard start, by a receiver while AppGuard runs, and by a 15-minute periodic job; a manifest receiver no longer gets `PACKAGE_ADDED` on Android 8+. A newly installed app can therefore wait up to ~15 minutes (longer under Doze) before *Notify* or *Protect* acts on it. *Protect* applies the chosen template and asks the framework to add the app to the scope; the framework's confirmation is still required.
- **Access alerts** count what the audit log records. With the *Modifications* logging level, accesses that were only observed are not counted.
- **Templates** carry modes only. A Simulate choice uses each app's own seed, device profile, carrier and locale values; location Simulate is not template-able because it needs per-app coordinates.
- Saved places and city presets are coordinates only; there is no map and no network access.

## Restricted identifiers (not offered)

IMEI/MEID, the hardware serial, and the IMSI/ICCID are behind `READ_PRIVILEGED_PHONE_STATE` for ordinary apps since Android 10. AppGuard makes no claims about them.

## Reliability

- Configuration changes are pushed to running apps by the framework (libxposed RemotePreferences change listener); there is no polling. Settings that are read at start-up (device profile, full build profile, locale and time zone, whether hooks are installed at all) need an app restart, which the editor points out.
- Besides the automatic crash guard, recovery is manual: switch the app's policy off, use the kill switch, or disable the module in the manager. All three take effect at the app's next start at the latest.
- A companion `config.json` that cannot be parsed is kept as `config.corrupt.json` and AppGuard starts from defaults. A leading UTF-8 byte-order mark (added by some Windows tools) is tolerated in the config and in imported backups.
