# eScripts

An Android app for managing Australian electronic prescription (eScript) tokens.
All data stays on your device — no accounts, no cloud sync.

## Features

- **Automatic SMS import** — scans your SMS inbox for eScript token links, and
  imports tokens from new messages as they arrive (needs the SMS permission,
  requested via the message icon in the top bar).
- **Manual import** — paste one or many eScript URLs, scan an eScript QR code
  with the camera, or share text/links into the app from any other app.
- **Organised by status** — Active, Archived and Completed tabs. Completed
  covers dispensed, expired and cancelled scripts.
- **QR code display** — tap a script for a full-screen scannable QR code, ready
  for the pharmacy. The page is generated locally from stored data, so it works
  even when the original eScript page is down (the QR token is what matters).
- **Medication details** — the token page is scraped for the medication line,
  which is then looked up in the [PBS public data API](https://data.pbs.gov.au/)
  to fill in brand name, generic name, strength, form and quantity.
- **Background status checks** — a daily WorkManager job re-checks active
  scripts and moves them to Completed when they've been dispensed, expired or
  cancelled. There's also a "Check now" button on each script.
- **Share** — share a single script from its page, or long-press to
  multi-select scripts in the list and share several links at once.

## Building

Requires JDK 17+ and an Android SDK (expected at `/opt/android-sdk` via
`local.properties`; adjust `sdk.dir` if yours lives elsewhere).

```sh
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # debug-signed, directly sideloadable
./gradlew test              # unit tests
```

> **Note:** the Gradle wrapper is pinned to Gradle 9.0.0 deliberately. AGP 8.x
> is incompatible with Gradle ≥ 9.6 (it uses an internal Gradle API removed in
> 9.6.0), so building with a system Gradle 9.6+ fails at configuration time.
> Moving to Gradle 9.6 means migrating to AGP 9.x (built-in Kotlin, new DSL).

Toolchain: Kotlin 2.3 / Jetpack Compose (Material 3) / Room / WorkManager /
OkHttp / ZXing, single-module app, minSdk 26, targetSdk 36.

## Architecture notes

- `token/TokenParser` — extracts token URLs from free text. In *strict* mode
  (automatic SMS import) unknown hosts are only accepted when the message looks
  prescription-related; known eScript hosts (eRx etc.) are always accepted.
  Manual imports are lenient.
- `net/ScriptFetcher` — best-effort scrape of the token page for a medication
  line and status keywords ("has been dispensed", "has expired", …). The token
  pages are not a stable API, so failure to parse simply leaves the script
  unchanged — status can always be set manually from the detail page.
- `net/PbsClient` — queries the PBS data API v3 (`items` endpoint, public
  anonymous subscription key) by generic then brand name, preferring an exact
  `schedule_form` match, e.g. "amoxicillin 500 mg capsule, 20".
- `data/` — Room, single `scripts` table keyed by token. Status enum:
  ACTIVE / ARCHIVED / DISPENSED / EXPIRED / CANCELLED; the last three render
  in the Completed tab.
- `work/StatusCheckWorker` — daily periodic job (network-constrained) calling
  `ScriptRepository.dailyCheck()`.
- UI is Compose with plain state-based navigation (list → detail / import).

## Privacy

- SMS access is used only to find eScript links; the matched message body is
  stored locally with the script for reference.
- Network requests go to the script's own token URL and the PBS public API.
  Nothing is uploaded anywhere.
