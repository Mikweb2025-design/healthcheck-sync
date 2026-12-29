# Health Check Sync

[![Donate with PayPal](https://img.shields.io/badge/Donate-PayPal-0070BA?style=for-the-badge&logo=paypal&logoColor=white)](https://www.paypal.com/donate/?business=info%40daniele-michelin.com&currency_code=EUR&no_recurring=1)

If this project helps you, you can support it with a **one-time donation** via PayPal (info@daniele-michelin.com). No subscription.

Android companion app for the **Health Check** Nextcloud app. It reads your [Health Connect](https://developer.android.com/health-and-fitness/guides/health-connect) data with the official API and pushes it, by itself every few hours, to **your own Nextcloud** and nowhere else.

Why an app: Health Connect's scheduled export only goes to Google Drive or Dropbox and its file format is undocumented. A small companion app that uses the public API is the robust way.

* Read-only: steps, distance, active calories, floors, heart rate, resting heart rate, HRV (RMSSD), SpO₂, VO₂ max, weight, body fat, blood pressure, blood glucose, sleep with stages, exercise sessions. You can switch every type off.
* Pairing by QR code, link or manual entry. Token kept in `EncryptedSharedPreferences`.
* HTTPS only (an opt-in switch allows plain http for private LAN addresses).
* WorkManager every 1-24 h (default 6 h) + "Sync now"; first run backfills 30 days (max 45, see Limits); later runs re-send the last 2 days; the cursor moves only when the server accepted the data.
* Home ring, freshness per data type, log of the last 50 syncs with plain-language errors, EN / DE / IT, dark and light.
* **No analytics, no telemetry, no ads, no network calls except to the server you pair.**
* License: AGPL-3.0-or-later. Protocol: `android-sync-contract` v1 of the Health Check repo (`docs/server-notes.md` lists what the app sends).

## Status of verification (please read)

| What | State |
|---|---|
| Unit tests (payload mapper, cursor planner, chunking, pairing parser, error mapping): 31 tests | pass (`./gradlew testDebugUnitTest`) |
| Debug and signed release build | build, release APK signature verified with `apksigner` |
| Run on an emulator (Android 15, arm64, Google APIs image, built-in Health Connect) | done, see "Emulator smoke test" |
| Full loop against a **real Nextcloud 35** with Health Check 0.7.0 (emulator, debug build, synthetic data): pairing link, first sync, idempotent re-sync, stale alert reset, revoked/rotated token, "disabled" answer | done 2026-12-09, no contract mismatch found in the app |
| Run on a **real phone** with real Health Connect data | **not done** |
| Background sync reliability on manufacturer-restricted phones (Xiaomi, Huawei, Samsung battery savers...) | **not verified** |
| Health Connect permission dialog on real devices | **not verified** |

## Emulator smoke test (what was actually run)

Android 15 arm64 emulator with the Health Connect module, debug build, `tools/mock_server.py` (validates every payload against the contract) on the host, reached at `http://10.0.2.2:18099`. Synthetic records were written with a debug-only helper (`app/src/debug`, not part of the release APK) and read permissions were granted with `adb shell pm grant`.

* Verified: onboarding, pairing by link with ping test, first sync with all types present in the records (steps, distance, active calories, heart rate, sleep with stages, blood pressure, glucose, weight, resting HR, workout), payload accepted by the contract validator, home ring / log / settings, error path when the server is down (plain-language message), light and dark mode, user agent `HealthCheckSync/0.1.0`.
* Finding: on the emulator Health Connect's own aggregation returned nothing for data written by an app that is not in its priority list. The app now falls back to summing the raw records per hour (one source per hour). On a real phone the aggregate path is normally the one used.
* Also verified against a real Nextcloud 35 (Docker) running Health Check 0.7.0 at `http://10.0.2.2:8112`: 942 raw rows stored for two seeded days, per-day values match the seeded records (steps, distance, kcal, heart rate, sleep stages, blood pressure, glucose, weight, resting HR, workout), a second "Sync now" stored 0 new rows, a rotated or revoked token shows "The server does not accept the token any more", the admin switching pushes off shows "The administrator turned off pushes". Local day boundaries (23:00 / 00:00 at +01:00) land on the right day.
* **Not verified**: QR scanning (no camera feed), the Health Connect permission dialog (permissions were granted by `adb`), WorkManager periodic runs over hours, battery-saver behaviour, real devices.

Screenshots in `docs/screenshots/` are real emulator captures with synthetic data.

## Install (sideload)

1. Download `healthcheck-sync-0.1.0.apk` and its `.sha256` from the [Releases](../../releases) page and check: `shasum -a 256 -c healthcheck-sync-0.1.0.apk.sha256`.
2. Open the APK on the phone, allow "install unknown apps" for your browser or file manager when asked.
3. Health Connect must exist: Android 14+ has it built in (Settings → Security & privacy → Privacy → Health Connect); Android 9-13 need the *Health Connect by Android* app from Google Play. The app guides you.

## Pair

1. Nextcloud → **Health Check → Data → Android sync** → create a pairing code (QR).
2. Open the app, read the short privacy note, tap **Scan QR code**. Alternatives: paste the `healthcheck://pair?...` link, or type the server (`https://cloud.example.org`, a `/nextcloud` sub-path is fine) and the token `hc_...`.
3. The app calls the server's ping endpoint. Green banner = paired; the first sync starts at once.

## Health Connect permissions

On the **Status** tab tap **Allow access** and allow all types you want. Also allow **"Access data in the background"** (and past data, where Android offers "history"), otherwise the automatic sync cannot read while the app is closed. You can change this any time under Settings → Open Health Connect → App permissions.

## Troubleshooting

| Message in the log | What to do |
|---|---|
| Token not accepted | Create a new pairing code in Nextcloud, unpair and pair again. |
| Pushes disabled | The Nextcloud admin or the Health Check settings turned Android sync off. |
| Secure connection failed | Wrong address or a certificate Android does not trust. Open the address in the phone's browser to check. |
| Health Connect did not allow reading in the background | Open the app and allow "Access data in the background". |
| Syncs stop after a few days | Manufacturer battery saver. Settings → Apps → Health Check Sync → Battery → *Unrestricted*. |
| Nothing for a data type | The source app (watch, scale) does not write it to Health Connect. Check Health Connect → Data and access. |

## Limits

* The server accepts data up to 45 days old: the first sync goes back at most 45 days (the setting says so). Older history: use the Health Connect export file with the server's import folder.
* Heart rate is thinned to one value per minute; blood-pressure pulse and weight body-fat are not sent.
* The release APK is not minified (R8 off, by design: simple and reproducible), so it is ~54 MB. Only arm64, armeabi-v7a and x86_64 are included.
* Not on Google Play. Updates are manual (download the new APK; same signing key).

## Build

```bash
export ANDROID_HOME=/path/to/android-sdk   # platform 36, build-tools 35/36, JDK 17
./gradlew testDebugUnitTest
./gradlew assembleDebug            # app/build/outputs/apk/debug/
./gradlew assembleRelease          # signed only if ~/.android-keys/healthcheck-sync.properties exists
```

Signing keys are never in this repository. `tools/mock_server.py` is a stdlib-only mock of the ingest endpoint that validates payloads against the contract (use `http://10.0.2.2:18099` from the emulator with the debug build).

## Privacy in one paragraph

The app reads only what you allow in Health Connect and sends it over HTTPS to the Nextcloud you paired, using the token you created. No other server, no analytics, no crash reporting, no ads. Settings, the sync log and the encrypted token stay on the phone. Unpair in Settings and the token is wiped; revoke permissions in Health Connect to stop reads.

## Deutsch (kurz)

Android-App, die Health-Connect-Daten (Schritte, Puls, Schlaf, Blutdruck, Blutzucker, Training ...) automatisch an die Health-Check-App in **deiner eigenen Nextcloud** sendet. Keine Analyse, kein Dritt-Server. Installation per APK (Sideload), Kopplung per QR-Code aus *Health Check → Daten → Android-Sync*. In Health Connect auch „Im Hintergrund auf Daten zugreifen“ erlauben. Der Server nimmt höchstens 45 Tage rückwirkend an. Nicht auf einem echten Telefon getestet (siehe Tabelle oben).

## Italiano (breve)

App Android che invia automaticamente i dati di Health Connect (passi, battito, sonno, pressione, glicemia, allenamenti ...) all'app Health Check sulla **tua** Nextcloud. Nessuna analisi, nessun server di terzi. Installazione da APK, abbinamento col QR in *Health Check → Dati → Sincronizzazione Android*. In Health Connect consenti anche "Accesso ai dati in background". Il server accetta al massimo 45 giorni indietro. Non provata su un telefono reale (vedi tabella sopra).
