# OnePieceTCG (Android)

Kotlin + Jetpack Compose Android app (minSdk 26 / targetSdk 36) for logging
a One Piece TCG collection.

## Structure

- `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml` —
  Gradle project setup using a version catalog.
- `app/` — the single application module, `src/main/java/com/chezley/onepiecetcg/`:
  - `MainActivity.kt` — entry point: seeds the catalog in the background and
    hosts the Compose UI with the theme chosen in Settings.
  - `AppGraph.kt` / `AppSettings.kt` — app-wide singletons (database,
    repositories, bundled play rates) and small preferences (theme, Quick
    buy marketplace, Collection sort).
  - `navigation/` — the six bottom-nav tabs (`OnePieceDestination`: Browse,
    Decks, Events (tournaments), Collection, Stats, Settings — same order as
    the website and iOS) and the card, deck, spoiler, tournament, matchups,
    account and legal routes (`RootScaffold`).
  - `domain/` — plain Kotlin ports of the shared logic, unit-tested on the
    JVM with the same cases as the website and iOS: `DeckRules`, `PlayRates`,
    `Printings` (alternate arts), `QuickBuy` (Cardmarket / TCGplayer lists),
    `BanList` (Competitive / Casual decks), `Prices`, `PriceHistory`, `Tournaments`, `Spoilers`, `HandOdds` (test
    hand and draw odds), `DeckHealth`, `Matchups`, `DeckDiff` (compare with
    tournament lists), `Account`, `Legal`, `CardSearch` (Browse filters),
    `CollectionList`, `CollectionStats` and `Backup` (the backup file shared
    with the website and iOS). Each names
    the web / Swift file it mirrors: change them together.
  - `data/` — Room persistence (`db/`, schema version 5 with `Migrations`
    keeping existing collections; a database that can't be read or migrated
    is moved aside as `.corrupt-<time>`, never deleted, and the user is told:
    `StoreRecovery`), domain models (`model/`), repositories (`repository/`:
    `CardRepository`, `DeckRepository`, `BackupRepository`), the
    `CatalogLoader`, `remote/RemoteData` (prices, play rates, tournaments and
    spoilers downloaded daily from logposedeck.com; the newer of the download
    and the bundled copy wins) and `account/AccountStore` (optional sign-in).
  - `ui/` — Compose screens: `screens/` (Browse, card detail, Collection,
    Stats, Settings), `decks/` (deck list, Leader picker, deck builder with
    play rates, art picker, Quick buy) and shared `components/`. Card art
    loads from the official card list with Coil; while loading (or offline)
    cards show as colored tiles.
- Catalog data: there is no copy in this module. The `syncCatalogAssets`
  task in `app/build.gradle.kts` copies the iOS app's bundled catalog
  (`../OnePieceTCG/OnePieceTCG/CatalogData/*.json`) and play rates into the
  APK's assets at build time, the same files the website syncs, so all three
  platforms ship identical data. `CatalogLoader` upserts every set on launch
  (new cards inserted, existing ones refreshed; owned cards and decks are
  never touched).

## Build & run

```bash
cd android
./gradlew assembleDebug
```

Open the `android/` directory in Android Studio to run on a device or
emulator directly.

## Test

```bash
cd android
./gradlew test
```

- `domain/` tests are plain JVM tests mirroring the website's and iOS tests.
- Repository, catalog, view-model and migration tests use Robolectric with
  Room (in-memory, or real v1 / v2 databases for `MigrationTest`).
- `AppSmokeTest` runs the whole app under Robolectric and walks every tab:
  Browse → a card page (copies per printing, alternate arts), building a
  deck (Leader picker, adding cards, choosing an alternate art, Quick buy,
  test hand, health check, compare, matchups), importing a tournament list,
  spoilers, Collection, Stats and Settings.

## What's here

The same features as the website and the iOS app: **Browse** (catalog grid,
search and filters, ±4 copies, upcoming-set spoilers), **card detail**
(alternate arts, copies per printing with a standard / alt-art total, stats,
effect, play rates, prices and a year of price history), **Decks** (Leader
picker sorted by play rate, Competitive and Casual tabs (Competitive decks
follow the official ban list, Casual decks only warn), 50-card deck builder
with tournament / OPTCGSim play rates and rule validation (including the
deckbuilding rules printed on some Leaders), alternate art per card, Quick buy to
Cardmarket / TCGplayer, copy list, test hand and draw odds, health check and
compare with tournament lists (Competitive decks), Leader matchups), **Events** (recent
tournaments, standings and decklists; import a list as a deck),
**Collection** (one row per card and printing; search, sort, standard /
alternate-art filter, steppers; **Scan** adds cards with the camera: CameraX
and ML Kit's on-device text recognition, `ui/screens/ScanScreen.kt`, matching
rules shared with web and iOS in `domain/CardScan.kt`), **Stats** (completion by color, category,
rarity and set; collection value and movers) and **Settings** (optional
account, theme, marketplace, backup export / import in the format shared
with the website and iOS, delete all data, catalog info, data sources,
privacy policy, version).

The scanner picks the art by comparing the card in the guide with each
printing's art (`domain/ArtMatch.kt`, shared with web and iOS): a clear match is
added straight away, otherwise you're asked with the best guess selected.

The website's QR code (`https://logposedeck.com/scan`) opens the scanner as a
verified **App Link** (`AndroidManifest.xml`). Verification needs the site's
`/.well-known/assetlinks.json`, which the Worker serves once it has
`ANDROID_CERT_SHA256`, the Play app-signing certificate's SHA-256 fingerprint
(see `web/README.md` → Scanner app links). Until then Android opens the link in
the browser scanner. Camera pictures are read on the device and never uploaded,
so the Play data-safety form doesn't change.

Differences from iOS:
- Sign in with Apple uses the web sign-in (like Google and Discord); iOS uses
  the native Apple button. All of them open in the browser and return to
  `logposedeck://auth`, using the server's app flow (`platform=ios`).
- The tournaments tab is labelled **Events** to fit six tabs.

## Google Play (internal testing)

The app ships to Google Play's **internal testing** track (Android's
TestFlight: up to 100 testers invited by email, no store review wait) from the
`testing` branch. `.github/workflows/play-internal.yml` runs on every push to
`testing` that touches `android/`, the bundled data or `VERSION` (or by hand:
Actions → *Google Play (internal testing)* → Run workflow, on `testing`). It
builds a signed App Bundle and uploads it to the internal track.

- **App:** package `com.logposedeck.android` (the `applicationId`; the Kotlin
  code stays in `com.chezley.onepiecetcg`), named **LogPoseDeck** like the iOS app.
  The package name is fixed for good on Play: never change it.
  Keep "One Piece" out of the name, icon and short description (trademark).
- **versionName** is `VERSION`. **versionCode** on CI is `1_000_000 + the
  commit count of testing`, so every upload is higher than the last, also
  after a data refresh with no version bump. Local builds use
  `major*10000 + minor*100 + patch`; don't upload them to Play.
- **Target API:** Play rejects new apps and updates below API 36 (since
  2026-08-31). `compileSdk` and `targetSdk` are 36.

### One-time setup (owner)

1. **Upload key.** On your own computer (`keytool` comes with Java / Android
   Studio), keep the file and passwords somewhere safe, e.g. a password
   manager. Never commit them:

   ```bash
   keytool -genkeypair -v -keystore upload.jks -alias upload \
     -keyalg RSA -keysize 4096 -validity 10000
   base64 -i upload.jks | tr -d '\n' > upload.jks.base64   # macOS; Linux: base64 -w0 upload.jks
   ```

2. **GitHub secrets** (repo → Settings → Secrets and variables → Actions →
   *Secrets*): `ANDROID_KEYSTORE_BASE64` (contents of `upload.jks.base64`),
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` (`upload`),
   `ANDROID_KEY_PASSWORD`. Run the workflow: it builds a signed bundle and
   keeps it as the run's artifact (`android-release-…`).
3. **Play Console** (play.google.com/console, one-time $25 developer
   account): *Create app* → LogPoseDeck, App, Free. Under *Test and release
   → Testing → Internal testing*:
   - *Testers*: create an email list with your testers' Google accounts.
   - *Create new release*: accept **Play App Signing** (Google keeps the app
     signing key; yours is only the upload key), upload the `.aab` from step
     2 **by hand**. Google requires the first bundle of a new app to be
     uploaded in the console. Roll it out.
   - Finish the *Dashboard → Set up your app* tasks Play asks for before
     testers can install: privacy policy URL (the website's privacy page),
     app access, ads (none), content rating, target audience, **data safety**
     (the anonymous practice statistics, ticket #168: App activity → *Other
     actions*, collected, not shared, not linked to anyone, for app
     functionality, required for the Practice tab's "how other players decided";
     with the optional account, ticket #132: Personal info → *Email address*,
     *Name* and *User IDs*; and, while signed in, the synced collection, decks
     and settings, ticket #133: App activity → *Other user-generated content*;
     each collected, not shared, linked to the account, optional, for app
     functionality and account management, deletable in the app; card images
     load from the official card list), and the app category.
4. **Automatic uploads.** Google Cloud console → a project → enable the
   *Google Play Android Developer API* → *IAM → Service accounts* → create one
   → *Keys* → add a JSON key. Play Console → *Users and permissions* → invite
   the service account's email, with access to LogPoseDeck and the *Release
   to testing tracks* permission. Add the whole JSON file as the secret
   `PLAY_SERVICE_ACCOUNT_JSON`.
   From then on every push to `testing` reaches the testers. While Play still
   calls the app a draft (setup in step 3 not finished) it only accepts draft
   releases: set the repository *variable* `PLAY_RELEASE_STATUS` to `draft`
   until then, and delete it afterwards.
5. **Invite testers**: copy the opt-in link from *Internal testing →
   Testers* and send it to them. They accept once, then install and update
   LogPoseDeck from the Play Store like any app.

Later, for a public release: personal developer accounts must first run a
*closed* test with at least 12 testers for 14 days before Play allows
production.
