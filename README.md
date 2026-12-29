# AppGuard

An LSPosed/Xposed module that controls, per app, how selected privacy-sensitive Android APIs behave
inside that app's process, with a local audit log. Target APKs are not modified.

**AppGuard 0.6.0** requires libxposed API 102 or newer. Check your framework before upgrading from 0.5.1.

The features below were checked on a device
runtime (Android 14 emulator, Vector 2.2, libxposed API 102). The companion app has consistent
identity personas, templates (including Simulate), policy cloning, one-tap scope management,
new-app handling, backup/restore, a 7-day privacy report with per-category insights, access and
threshold alerts, a Quick Settings kill switch, and light/dark/system themes.

| Feature | State | Details |
|---|---|---|
| Android ID (Simulate) | Verified | Also `getStringForUser` and the settings provider `query`/`call` paths. [Verification](docs/VERIFICATION.md) |
| Device model/manufacturer (Simulate) | Verified | Optional full profile: fingerprint, build id, hardware, board, SoC, `ro.*` properties, WebView user agent |
| Advertising ID & App Set ID (Restrict / Simulate) | Verified | Restrict = zeroed ID with limit ad tracking; answered at the service binding, so SDKs that bind it themselves are covered |
| Locale & time zone (Simulate) | Verified | Optionally matched to the simulated carrier's country |
| Location via `LocationManager` (Restrict / Simulate) | Verified | Optional natural drift; offline city presets and saved places |
| Location via Google Play services (Restrict / Simulate) | Verified | `FusedLocationProviderClient` fixes are rewritten in the app process |
| Geocoder (Restrict / Simulate) | Verified | Reverse lookups of leaked real coordinates resolve to the simulated place |
| Wi-Fi network identity (Restrict / Simulate) | Verified | SSID, BSSID, MAC, local IP, nearby-network scans |
| Installed app list (Restrict) | Verified | Hides user-installed apps from package queries, with a per-app allow-list |
| Contacts, call log & calendar (Restrict per source) | Verified | `ContentResolver` and `ContentProviderClient`; columns are kept so apps don't crash |
| Photos, videos & audio (Restrict per type) | Verified | MediaStore queries return no rows |
| Camera & microphone (Audit only / Restrict) | Verified | Restrict: no cameras; recordings hear silence |
| Phone & SIM info (Restrict / Simulate carrier) | Verified | Operator, country, ServiceState, cell MCC/MNC **and** tower details (TAC, CI, PCI, EARFCN) |
| Audit log (local, filterable, grouped, JSON/CSV export) | Verified | 7-day sparklines per category, alert thresholds |
| Clipboard reads (Restrict) | Verified | Writes and keyboard paste are never affected |
| Sensors (Audit only / Restrict by group) | Verified | Motion, compass, environment, activity, body groups |
| Crash-loop protection | Verified | Suspends a policy after 3 start-up crashes |

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" width="240" alt="Home: protection status, coverage by category and privacy report"><br><sub>Home</sub></td>
    <td align="center"><img src="docs/screenshots/apps.png" width="240" alt="App list with icons for each protected category"><br><sub>Apps</sub></td>
    <td align="center"><img src="docs/screenshots/policy.png" width="240" alt="Per-app policy editor header"><br><sub>Policy editor</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/policy_details.png" width="240" alt="Network section in Simulate mode with the synthetic router preview"><br><sub>Network &amp; SIM controls</sub></td>
    <td align="center"><img src="docs/screenshots/audit.png" width="240" alt="Audit log of simulated and restricted accesses"><br><sub>Audit log</sub></td>
    <td align="center"><img src="docs/screenshots/about.png" width="240" alt="Settings: feature verification status and About panel"><br><sub>Diagnostics &amp; About</sub></td>
  </tr>
</table>

See [docs/LIMITATIONS.md](docs/LIMITATIONS.md) before relying on any control, and
[docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) for tested environments.

## How it works

```
 ┌──────────────── AppGuard app (companion) ────────────────┐
 │ UI (Compose M3) → PolicyRepository                         │
 │   files/config.json  (canonical, private, atomic writes)   │
 │   └─publish─► "policies" libxposed RemotePreferences       │
 │               (framework-managed, readable only by         │
 │               processes in module scope)                   │
 │ AuditProvider ◄── ContentResolver.call("append") ─────────┐│
 │   (caller authenticated by binder uid; SQLite, bounded)   ││
 └────────────────────────────────────────────────────────────┘│
 ┌──────── target app process (in module scope) ─────────┐    │
 │ XposedEntry → RemotePolicySource (RemotePreferences,   │    │
 │   reads only p:<own package>, push-updated on change)  │    │
 │ → PolicyResolver (pure, from :policy)                  │    │
 │ → *Hooks objects per feature (GuardedHook base)        │    │
 │ → AuditClient (non-blocking, coalescing, batched) ─────┼────┘
 └────────────────────────────────────────────────────────┘
```

Project layout:

| Module | Contents |
|---|---|
| `:policy` (JVM) | Policy models, resolution, validation, schema/codec, synthetic identifiers and cells, location validation and drift, city presets, sensor groups, carrier/device/locale profiles, personas, templates, cloning, backup codec, audit model, redaction, CSV/JSON export, feature registry. 98 unit tests. |
| `:app` | `hook/` libxposed runtime · `config/` config bridge · `audit/` audit service · `apps/` app enumeration · `service/` notifications, new-app job, tile · `ui/` Compose screens |
| `:testapp` | Probe app (flavors `target` and `control`) that calls every intercepted API and logs `AGProbe:` lines |
| `tools/verify` | Scripts used for on-device verification |

Key design rules, enforced in code:

- **Nothing is hooked** in a scoped app unless its own package has an enabled, valid policy when the process starts.
- A process only ever decodes the record keyed by its own package, and a record whose embedded package name differs is rejected.
- Every hook is wrapped by `GuardedHook`. Exceptions, missing or corrupt config, or an unsupported schema all **fail open**: the original behavior is kept.
- Hooks never deliver app callbacks from inside a hook, so app code that calls location APIs from a callback is still intercepted.
- System and emergency components (`android`, phone, telecom, SystemUI, Settings, Play services, …) can never receive a policy.
- An audit event says SUCCEEDED only when the hook itself produced the value the app received, or read back the change it made.

## Requirements

- Rooted Android 10+ (tested on Android 14) with Magisk or KernelSU.
- LSPosed, or a fork such as Vector, with **libxposed API 102+**.

## Install and configure

1. Download the APK from [Releases](https://github.com/imkamaran/AppGuard/releases), or build it (see below).
2. Install it: `adb install -r AppGuard-<version>.apk`.
3. In the LSPosed/Vector manager, enable **AppGuard**.
   - With Vector's CLI: `su -c '/data/adb/lspd/cli modules enable io.github.imkamaran.appguard'`.
4. Open AppGuard. Home should show *Protection active* (service bound via libxposed).
5. Open **Apps**, choose an app, enable its policy and select the controls you want. Tap **Save** to apply your changes. If the app is outside the module scope, confirm the framework’s scope request or use **Add to scope**.
   - Vector's CLI also works: `su -c '/data/adb/lspd/cli scope set io.github.imkamaran.appguard com.example.target/0'`.
6. Force-stop the target app (the editor has a root button for this) and start it again. Its page should then show *Last start reported …* and per-feature *Hooks installed*.

Saved changes to Allow/Restrict/Simulate, location coordinates, the Android ID and audit settings are pushed to running apps through RemotePreferences. The Home kill switch takes effect immediately. Device-info simulation (including the full build profile) and the locale and time zone apply at the next app start; the editor says when a restart is needed.

## Build

```sh
# JDK 17+ (Android Studio's bundled JBR 21 works). Set sdk.dir in local.properties.
./gradlew :policy:test                 # unit tests (JVM)
./gradlew :app:assembleRelease         # module APK
./gradlew :testapp:assembleDebug       # probe APKs: target + control flavors
```

Release builds are signed with the key named in a root `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; never committed). Without that file
they fall back to your local debug key, which cannot update the published APK.

Toolchain: Gradle 9.4.1, AGP 9.2.1 (built-in Kotlin 2.2.10), compileSdk 37, minSdk 29,
targetSdk 34, Compose BOM 2025.08.00, kotlinx-serialization 1.9.0, libxposed API & Service 102.0.0 (`api` compileOnly, `service` implementation).
All versions are pinned in `gradle/libs.versions.toml`.

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Home: *Module not active* | Module not enabled in the manager; force-stop AppGuard after enabling. |
| Policy page: *No report from this app yet* | App not in module scope (use **Add to scope**), or not restarted since the policy was enabled. |
| Framework log: `cannot open remote preferences` | Open AppGuard once while the module is active so it publishes the configuration. |
| Settings → diagnostics: *Remote preferences NOT supported* | The framework lacks `PROP_CAP_REMOTE`; policies cannot reach apps. Update LSPosed/Vector. |
| Framework log: `no policy applied …: corrupt policy record / unsupported schema N` | Stored data is invalid or newer than the module; the app runs unmodified. Re-save the policy in AppGuard or update the module. |
| Framework log: `cannot deliver audit events … Unknown authority` | AppGuard was not visible to the app (Android 11+ package visibility). Open AppGuard once; it renews visibility grants on each start and after boot. |
| An app misbehaves | Switch its policy off, or use the kill switch on Home. As a last resort, disable the module in the manager. |
| Policy page: *CRASH_GUARD … policy suspended* | The app crashed 3 times right after start with this policy. Change or re-save the policy to try again. |

Framework logs: Vector `su -c '/data/adb/lspd/cli log cat'`; LSPosed: manager → Logs. Lines start with `AppGuard:`.

## Privacy of AppGuard itself

No network permission, accounts or telemetry. Audit events are stored only in AppGuard's private database, with bounded retention (age and count). Clipboard contents and real identifiers are never logged. Synthetic values and coordinates (rounded to about 1 km) appear in event details only when redaction is turned off.

## Author

Built by [@imkamaran](https://github.com/imkamaran) on GitHub.

## License

[GPL-3.0](LICENSE). AppGuard is free software: you can redistribute it and/or modify it under the
terms of the GNU General Public License, version 3 or later.
