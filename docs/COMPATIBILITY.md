# Compatibility matrix

## Tested environment

| Item | Value |
|---|---|
| Device | Android Emulator, `sdk_gphone64_x86_64` (Google Play image), build `UE1A.230829.036.A4` |
| Android | 14, API 34, `user` build |
| Root | KernelSU with Zygisk Next 1.5.3 |
| Hook framework | Vector 2.2 (version code 3080, JingMatrix), native libxposed API 102: `META-INF/xposed` entry, RemotePreferences, `XposedService` |
| Other active modules on the device | Play Integrity Fix, TEESimulator, COPG, SUSFS. None scoped the probe apps. |
| Module build | AppGuard 0.5.1 + v0.6 changes, debug, AGP 9.2.1, Kotlin 2.2.10, targetSdk 34 |
| Probe build | `play-services-location` 21.4.0, `play-services-ads-identifier` 18.3.0, `play-services-appset` 16.1.0, not minified |
| Test date | 2026-12-29 (earlier features first verified 2026-10-20 under Vector's legacy bridge, re-verified on native API 102) |

## Feature × Android version

| Feature | Interception point | API 29–30 | API 31–33 | API 34 | API 35+ |
|---|---|---|---|---|---|
| Android ID | `Settings.Secure.getString` / `getStringForUser`, settings provider `query`/`call` | expected | expected | **verified** | expected, untested |
| Device info | `android.os.Build` static fields; full profile adds `SystemProperties.get`, WebView UA | expected (`SOC_*` fields absent before 31, skipped) | expected | **verified** | expected, untested |
| Advertising ID | `bindService` (ads identifier action), local binder | expected | expected | **verified** | expected, untested |
| App Set ID | `AppSetIdInfo.getId` (app class loader) | expected | expected | **verified** (non-minified probe) | expected, untested |
| Locale & time zone | `Locale`/`LocaleList`/`TimeZone.setDefault` | expected | expected | **verified** | expected, untested |
| Last-known / current location | `LocationManager.getLastKnownLocation`, `getCurrentLocation` (API 30+) | current location not hooked on 29 (method added in 30) | expected | **verified** | expected, untested |
| Location updates | `requestLocationUpdates` (all overloads), `removeUpdates` | expected | expected | **verified** (listener + PendingIntent) | expected, untested |
| Single update | `requestSingleUpdate` | hooked, untested | hooked, untested | hooked, untested | method deprecated; may be absent |
| Play services location | `Location.CREATOR.createFromParcel`; `bindService` (location action) | expected | expected | **verified** (last, current, updates; Restrict → `API_UNAVAILABLE`) | expected, untested |
| Geocoder | `Geocoder.getFromLocation*` (listener variants API 33+) | expected (sync overloads only) | expected (listener variants from 33) | **verified** | expected, untested |
| Installed apps | `ApplicationPackageManager` list and lookup methods | expected | expected | **verified** | expected, untested |
| Camera | `CameraManager.getCameraIdList`/`openCamera`, legacy `Camera` | expected | expected | **verified** | expected, untested |
| Microphone | `AudioRecord.startRecording`/`read`, `MediaRecorder.setAudioSource`/`prepare` | expected | expected | **verified** | expected, untested |
| MediaStore | `ContentResolver`/`ContentProviderClient.query` on `media` | expected | expected | **verified** | expected, untested |
| Contacts, call log & calendar | `ContentResolver`/`ContentProviderClient.query` | expected | expected | **verified** | expected, untested |
| Phone & SIM, cell details | TelephonyManager, SubscriptionManager, ServiceState, CellIdentity* | expected (`CellIdentityNr` from 29) | expected | **verified** (LTE serving cell on the emulator) | expected, untested |
| Clipboard reads | `ClipboardManager` read methods | expected | expected | **verified** | expected, untested |
| Sensors | `SensorManager.getSensorList/getDefaultSensor/registerListener/requestTriggerSensor` | expected | expected | **verified** | expected, untested |
| Crash guard | default uncaught-exception handler | expected | expected | **verified** | expected, untested |

"Expected" means the hooked methods exist with the same signatures on those versions according to the public SDK. No device has confirmed it. Hooks attach to every declared overload by name and report how many they found, for example `requestLocationUpdates=12` on API 34. A version that reshapes these methods shows up in the app's runtime status, not as a silent failure. Hidden classes (`ApplicationPackageManager`, `ContextImpl`, `SystemProperties`) are reached by reflection; if a future release blocks one, that feature reports a hook failure and the app is left unmodified.

## Architectures

The module contains no native code, so it is ABI-independent. Testing was done on x86_64 only. arm64-v8a is expected to behave identically but has not been tested on hardware.

## Frameworks

| Framework | Status |
|---|---|
| Vector 2.2 (libxposed API 102) | Verified |
| LSPosed with libxposed API 102+ | Supported, untested (requires `PROP_CAP_REMOTE` for RemotePreferences; Settings → Compatibility diagnostics shows it) |
| Legacy-only frameworks (API < 102, EdXposed) | Unsupported: AppGuard no longer ships the legacy `assets/xposed_init` entry |
