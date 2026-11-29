# eScripts

An Android app that keeps Australian electronic prescription (eScript) tokens.
All data stays on the device. There are no accounts and no cloud sync.

Fully written by Claude Fable 5. Good work, Claude!

## Features

- **SMS import** — the app finds eScript links in the SMS inbox and in new
  messages. This needs the SMS permission (tap the message icon in the top
  bar).
- **Manual import** — paste eScript URLs or bare tokens, scan an eScript QR
  code or Code 128 barcode, or share text into the app from a different app.
- **Status tabs** — Active, Archived, and Completed. The Completed tab shows
  the scripts that are dispensed, expired, or cancelled.
- **QR code and barcode display** — tap a script to show a QR code, copyable
  token, and Code 128 linear barcode for the pharmacy. All barcodes encode the
  bare prescription token (DSPID) from local data, matching official eRx token
  pages even when offline.
- **Medication details** — the app reads the medication line from the token
  page. It then gets the brand name, generic name, strength, form, and
  quantity from the [PBS public data API](https://data.pbs.gov.au/).
- **Daily status check** — a WorkManager job examines the active scripts each
  day. It moves dispensed, expired, or cancelled scripts to Completed. Each
  script also has a "Check now" button.
- **Share** — share one script from its page, or long-press to select many
  scripts in the list and share their links.

## Build

You need JDK 17+ and an Android SDK. Set `sdk.dir` in `local.properties`
(default: `/opt/android-sdk`).

```sh
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # debug-signed, can be sideloaded
./gradlew test              # unit tests
```

> **Note:** the Gradle wrapper stays at Gradle 9.0.0. AGP 8.x uses an internal
> Gradle API that Gradle 9.6.0 removed. To use Gradle ≥ 9.6, first move to
> AGP 9.x.

Toolchain: Kotlin 2.3 / Jetpack Compose (Material 3) / Room / WorkManager /
OkHttp / ZXing. One module, minSdk 26, targetSdk 36.

## Architecture

- `token/TokenParser` — finds token URLs (and bare tokens in lenient mode) in
  free text. Strict mode (SMS import) accepts allowlisted eScript hosts only.
  Manual import, share, and QR/barcode scanning use lenient mode and map bare
  tokens to the canonical eRx URL.
- `net/ScriptFetcher` — reads the token page for a medication line and status
  keywords ("has been dispensed", "has expired", …). The token pages are not a
  stable API. If the parse fails, the script does not change. You can set the
  status manually on the detail page.
- `net/PbsClient` — queries the PBS data API v3 (`items` endpoint, public
  anonymous key). It tries the generic name, then the brand name. It prefers
  an exact `schedule_form` match, for example "amoxicillin 500 mg capsule,
  20".
- `data/` — Room, one `scripts` table with the token as key. Status:
  ACTIVE / ARCHIVED / DISPENSED / EXPIRED / CANCELLED. The last three show in
  the Completed tab.
- `work/StatusCheckWorker` — daily job (network necessary) that calls
  `ScriptRepository.dailyCheck()`.
- The UI is Compose with state-based navigation (list → detail / import).

## Privacy

- The app reads SMS only to find eScript links. It keeps the matched message
  body with the script.
- The app connects only to the script's token URL and the PBS public API. It
  does not upload data.
