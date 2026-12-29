# Showzam

Identifies a film or TV episode from its dialogue. Speak it, play it near the phone, import a file, or type a line.

## How it works
Audio → Android speech recognition → up to 8 distinct lines → Wyzie `/identify` → (fallback) Wyzie `/quote`, then a scrape of Yarn's public search page → ranking → TMDB details.

## Layout
- `core/` pure Kotlin: ranking, fallback, update, ad and notification rules, config validation, unit tests
- `app/` Android app (Compose, Room, WorkManager, Media3)
- `apps-script/` backend and its tests
- `legal/`, `docs/`, `.github/workflows/`

## APIs and credentials
| Service | Credential | Where |
|---|---|---|
| Wyzie | API key | Script Property `WYZIE_KEY`, or user setting |
| TMDB | read token | Script Property `TMDB_TOKEN`, or user setting |
| GitHub Releases | none | repository name is set by CI |
| AdMob | unit IDs | Actions variables |
| Signing | keystore | Actions secrets |

Setup, deployment, ads, building and releasing: [docs/SETUP.md](docs/SETUP.md). Sheet columns: [docs/SHEETS.md](docs/SHEETS.md). Contracts: [docs/API.md](docs/API.md).

## Testing
CI runs `./gradlew :core:test :app:lintDebug :app:assembleDebug` and `node apps-script/test.js`. Emulator UI tests run from the CI workflow's manual trigger.

## Decisions
- **minSdk 26**: notification channels, overlay window type and adaptive icons without compatibility paths. **compile/target SDK 36**. Versions are conservative pins; check for newer ones.
- File transcription needs **Android 13+**, the first version whose recogniser accepts supplied audio, and the device's recogniser must support it. Typing works everywhere.
- OkHttp and kotlinx.serialization are used without Retrofit.
- Widgets use RemoteViews instead of Glance.
- Yarn has no public API, so its search page is scraped (parser written from a saved page; it breaks if the layout changes). Yarn runs a browser check that the background request cannot pass, so the reliable route is **Search this line on Yarn**: a visible in-app page that the user identifies from. The app does not try to get past the check automatically. Read Yarn's terms (getyarn.io/legal) before release; set `yarn` to disabled in the Providers sheet to turn it off.
- Manual dependency injection keeps the app small.

## Known limits
- Some recognisers beep when they restart, and recognising speech from a speaker is much weaker than from a person.
- Trailers open in YouTube. The built-in player plays only clips you list and are licensed to use.
- The install date is local: clearing data or reinstalling resets the 90-day clock.
- A forced update applies only after a successful release check in the last 24 hours, so offline users are never locked out.
- Below the minimum supported version but younger than 90 days, the app warns but does not block.
- The free-session count is local and also resets with app data.
- Database is version 1; add a Room migration before changing the schema.
- Share images have no QR code, and ads are banner and interstitial only.

## Capacity on a free Wyzie key
A lookup costs 2 requests per line, up to 16. A free key's 1,000 a day is therefore about 55 to 60 lookups **shared by everyone using your backend**. Beyond that you need a paid key, or users add their own in Settings.

