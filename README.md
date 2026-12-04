# PairSync

PairSync is a private, consent based companion app for two people in a relationship. It shares
device activity (notifications, call logs, SMS and a daily screen-time overview) and keeps both
home & lock screen wallpapers in sync — in real time.

Everything is built with **Kotlin**, **Jetpack Compose (Material 3)**, **Gradle Kotlin DSL**,
**Coroutines / StateFlow** and the official **Supabase Kotlin SDK**.

| | |
|---|---|
| Language | Kotlin 2.2.0 |
| Build | Gradle 8.11.1 (wrapper), Android Gradle Plugin 8.9.2, JDK 17 |
| UI | Jetpack Compose (BOM 2024.10.01), Material 3, dark mode first |
| Architecture | MVVM (ViewModel + StateFlow), repository layer, background services |
| Backend | Supabase Kotlin SDK 3.2.0 (PostgREST, Realtime, Storage) on Ktor 3.2.3 (Android engine) |
| `minSdk` | 26 |
| `targetSdk` / `compileSdk` | 35 |

---

## 1. Project layout

```
pairsync-android/
├── .github/workflows/build-apk.yml   # GitHub Actions: cloud APK build + artifact upload
├── build.gradle.kts                  # root plugin declaration (AGP, Kotlin, Compose, serialization)
├── settings.gradle.kts               # repositories + :app module
├── gradle.properties                 # android.useAndroidX=true, JVM args, caching
├── gradle/wrapper/                   # Gradle 8.9 wrapper
├── gradlew / gradlew.bat
└── app/
    ├── build.gradle.kts              # SDK levels, BuildConfig fields, dependencies
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/                      # icons, strings, theme, backup rules
        └── java/com/pairsync/app/
            ├── MainActivity.kt       # hosts the Compose tree, locks on ON_START
            ├── PairSyncApp.kt        # Application: channels + device identity
            ├── data/
            │   ├── local/            # AppPreferences (settings), PinStore (EncryptedSharedPreferences)
            │   ├── model/            # @Serializable entities + UI models
            │   └── remote/           # SupabaseProvider, PairRepository
            ├── service/              # foreground service, collectors, observers, wallpaper, realtime
            ├── ui/                   # ViewModel, theme, screens, components
            └── util/                 # image compression, permissions, contacts, media, time
```

## 2. Build configuration

`app/build.gradle.kts` exposes the Supabase credentials through `BuildConfig`:

```kotlin
buildFeatures {
    compose = true
    buildConfig = true
}

val supabaseUrl = System.getenv("SUPABASE_URL") ?: project.findProperty("SUPABASE_URL") ?: ""
val supabaseAnonKey = System.getenv("SUPABASE_ANON_KEY") ?: project.findProperty("SUPABASE_ANON_KEY") ?: ""

buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
```

Values are resolved from the environment first and from a Gradle property second, so the same
project builds locally and in CI.

### Local build

```bash
export ANDROID_HOME=/path/to/android-sdk
export SUPABASE_URL="https://<project-ref>.supabase.co"
export SUPABASE_ANON_KEY="<anon-key>"
./gradlew assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```

Without credentials the app still starts and shows the setup wizard; all remote features report
that Supabase is not configured.

## 3. GitHub Actions

`.github/workflows/build-apk.yml` runs on every push to `main` and on manual dispatch:

1. `actions/checkout@v4`
2. `actions/setup-java@v4` (temurin, JDK 17)
3. `gradle/actions/setup-gradle@v4` + `chmod +x gradlew` (installs the wrapper when it is missing)
4. `./gradlew assembleDebug` with `SUPABASE_URL` / `SUPABASE_ANON_KEY` taken from repository secrets
5. `actions/upload-artifact@v4` uploads `app/build/outputs/apk/debug/app-debug.apk` as the
   **PairSync-debug-apk** artifact

Add the two secrets under *Settings → Secrets and variables → Actions*.

## 4. Supabase schema

The app expects the following tables (already created in the project):

| Table | Columns |
|---|---|
| `rooms` | `pair_code` (text PK), `user_a_id` (text), `user_b_id` (text) |
| `device_status` | `user_id` (text PK), `pair_code`, `display_name`, `current_wallpaper_url`, `battery_level` (int), `is_charging` (bool), `app_usage_json` (jsonb), `last_seen` (timestamptz) |
| `activity_feed` | `id` (bigint PK), `user_id`, `pair_code`, `type` (`notification` / `call` / `sms`), `title`, `body`, `timestamp` (timestamptz) |

Storage bucket: `wallpapers` (public).

For instant wallpaper updates, add `device_status` to the `supabase_realtime` publication. If the
table is not published, PairSync falls back to a 60 second poll, so remote wallpapers still arrive.

## 5. Features

### Local PIN lock
* First launch asks for a 4 digit PIN, stored in `EncryptedSharedPreferences`
  (`androidx.security:security-crypto`, AES256-GCM master key, with a safe fallback).
* `MainActivity.onStart()` locks the app on every cold start and whenever it returns from the
  background. Opening the system image picker is the only exception.
* The PIN can be changed in *Controls*.

### Pairing
* A persistent random `user_id` (UUID) plus a display name are created on first launch.
* **Create pair code**: a random 6 character code is inserted into `rooms` as `user_a_id`; the app
  polls the room until the partner joins.
* **Join pair code**: the entered code is looked up and `rooms.user_b_id` is set to this device.

### One-time permission setup
A compact checklist with live status for

1. Notification access (`Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`)
2. App usage access (`Settings.ACTION_USAGE_ACCESS_SETTINGS`)
3. Call logs & SMS (runtime permissions `READ_CALL_LOG`, `READ_SMS`, `RECEIVE_SMS`)
4. Battery optimisations (`Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)

plus the tip: *“If Notification or Usage access is greyed out on Android 13+, open App Info →
3-dot menu → Allow restricted settings.”*

### Wallpaper sync
* `WallpaperManager.getDrawable()` is captured on start-up and periodically, scaled to 1080 px,
  encoded as JPEG (quality 80, hard limit 500 KB) and uploaded to
  `wallpapers/{user_id}_current.jpg` (upsert). The device row is updated with a cache busted URL
  (`?t=<timestamp>`).
* The partner's wallpaper is previewed with Coil. **Set wallpaper** opens
  `ActivityResultContracts.PickVisualMedia` (image only), compresses the selection, uploads it to
  `wallpapers/{partner_user_id}_remote.jpg` and points the partner's `device_status` row to it.
* Incoming wallpaper changes are received through Supabase Realtime (and a 60 s poll as
  fallback), downloaded in the background and applied with `WallpaperManager.setBitmap()`.
* A perceptual signature prevents the two devices from pushing the same image back and forth.

### Activity monitoring
| Source | Implementation |
|---|---|
| Notifications | `SyncNotificationListenerService` (ignores system, ongoing and PairSync's own notifications) |
| SMS | `SmsReceiver` (`SMS_RECEIVED`) + `SmsContentObserver` on `content://sms` |
| Calls | `CallLogObserver` on `CallLog.Calls.CONTENT_URI` (incoming, outgoing, missed) |
| Usage & battery | `UsageStatsManager` (top 6 apps today) + `BatteryManager`, every 15 minutes and on app open |

Every entry is written to `activity_feed` and can be paused individually.

### Background reliability
`SyncForegroundService` runs as a persistent `dataSync` foreground service. It keeps the presence
heartbeat, the 15 minute usage collection, the wallpaper upload, the realtime subscription and the
call/SMS observers alive. It is restarted after a reboot by `BootCompletedReceiver`.

### Controls
* Disable all PairSync notifications (silent `IMPORTANCE_MIN` channel for the service).
* Granular sharing switches for notifications, calls, SMS, app usage and remote wallpaper control.
* Change PIN and unpair device.

## 6. Privacy model

* Nothing is shared before both devices are paired with a shared code.
* Every category can be paused individually; disabling all PairSync notifications silences the app.
* The shared feed and the wallpapers are only reachable through the anonymous Supabase key that is
  compiled into the app — add row level security policies for a hardened deployment.
