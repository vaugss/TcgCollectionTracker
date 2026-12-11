# Roadmap

The plan in phases, what each one delivered, and the decisions taken on the way. Phases 1–4 are
built; 5 is under way and 6 comes last. Diagrams of how the app is built are in [ARCHITECTURE.md](ARCHITECTURE.md).

| # | Phase | Status |
| --- | --- | --- |
| 1 | Foundation | Done (PR #1, #2) |
| 2 | Scanning | Done (PR #3, #5) |
| 3 | Accounts and data | Done (PR #4, #6, #7) |
| 4 | More card games, sorting and dashboards | Done (PR #8, #9) |
| 5 | Secure coding | In progress on `feat/secure-coding` |
| 6 | Play Store publication | Last |

## 1. Foundation — done

Collections per game, add cards by search, the collection list with prices, card detail with
flip and rotate, editing quantity, condition, finish and language, 6 languages (English, German,
Spanish, French, Italian, Brazilian Portuguese).

## 2. Scanning — done

CameraX photo, card outline found and straightened, ML Kit text recognition, lookup by set and
number or by name, comparison of the photo with each candidate printing (art hash, whole card,
on-device image model), a confirm popup that asks only on close calls.

## 3. Accounts and data — done

Google and email sign-in with a profile, cloud sync through Firestore, CSV / Excel / JSON export
of one or all collections, backup to a zip and restore (replace or merge), euro or dollar prices.

## 4. More card games, sorting and dashboards — done

Pokémon TCG, Disney Lorcana and Flesh and Blood next to Magic: collections, search, scanning,
prices where the source has them, export columns per game (merged, PR #8).

Then (PR #9): sort a collection by date added, name, set and number, price, rarity, the game's colour and its
cost, either way, remembered per collection. Dashboards per collection and per game: copies,
unique cards, value, cards per rarity, the five most expensive cards, how concentrated the value
is, and each game's own breakdowns. The architecture document with PlantUML diagrams.

## Decisions taken

- **Work flow**: one `feat/<area>` branch collects related changes, one commit per logical step;
  tests, lint and the debug build pass before each commit; the branch is deleted locally and on
  GitHub once its PR is merged.
- **Scanning**: continuous scan (one card after another, reviewed at the end) replaced the binder
  page scan. Equal copies (same printing, language, condition and finish) are one stack with a
  quantity, also for scanned cards.
- **Data sources**: the app never names where card data comes from (no source names or links in
  any screen, export or backup); market names (TCGplayer, Cardmarket) may be shown. Every source's
  rate limits are respected, and answers are cached for a day.
- **Prices**: one price per market is kept, so euro and dollar prices sit side by side; the user
  picks the currency. A game priced in one currency only (Lorcana: dollars) shows that one.
  Flesh and Blood has no prices.
- **Accounts and sync**: Firebase is optional — without `google-services.json` the app works with
  test accounts kept in memory and no sync. Sync is last write wins per record, deletions travel as
  tombstones, and photos and prices stay on the phone. Restoring a backup holds sync until it ends.
- **Dashboards**: charts are drawn with Compose (no chart library); the app is dark only, and
  chart colours are checked against its surfaces.
- **Documentation**: diagrams are PlantUML sources rendered to SVG with a local jar
  (`tools/render-diagrams.ps1`).

## 5. Secure coding — in progress

**Done on `feat/secure-coding`:**
- The limits below, in the fields (they stop at the limit and say so), in the use cases (adding,
  scanning, editing) and in backup restore; going over shows how many cards still fit. Typed text
  is trimmed, NFC-normalised and stripped of control, invisible and bidi characters.
- A stored card name may be up to 200 characters, because real card names exist that are longer
  than 100 (the longest Magic card name has 141); typed and searched names stop at 100.
- Values put in a URL path are encoded as one path segment; a Magic search can't step out of the
  paper-only filter; CSV cells can't start a formula.
- Backups: entry count and unpacked size capped, photo names must be the app's own, every field
  checked; totals checked before anything changes. Sync skips records the app couldn't have
  written.
- Firestore rules with field validation in `backend/firebase/firestore.rules`.
- HTTPS only (network security config), timeouts and a 64 MB answer cap, an image host
  allow-list; release builds drop verbose, debug and info logs, the lookup log is debug-only.
- A test fails the build if raw or string-built SQL appears; lint security checks are errors;
  CodeQL and Dependabot configured; `SECURITY.md`.
- CodeQL runs on demand only: its Kotlin extractor doesn't support Kotlin 2.5 yet. Put the push,
  pull request and weekly triggers back once a CodeQL release does.

- Scanned set codes and numbers must look printed before a lookup; App Check in the app (Play
  Integrity in release builds, a debug token in debug builds); rules tests for the Firestore
  emulator in `backend/firebase/rules-test`.

**Decided (2026-12-11): no database encryption.** The database holds collections and card data, no
passwords, payment data or tokens; it sits in the app's private storage, which other apps can't read
and which Android encrypts on nearly every phone (required for phones launched with Android 10 or
later; the app supports 8 and up), and it is left out of Android's cloud backup. Encrypting it again (SQLCipher) would add a key to manage and slow the app
down for little gain. To be revisited if the app ever stores something sensitive.

**Left for later in this phase:** the console steps in
[firebase-setup.md](firebase-setup.md#7-protect-the-project-before-publishing) (App Check
enforcement, email enumeration protection, password policy, API key restrictions), running the
rules tests (they download the Firestore emulator), and a MobSF scan of the release APK.


Goal: make the app harder to attack or misuse, following the OWASP Mobile Application Security
Verification Standard (MASVS) as the checklist. Each item ends with tests where it can.

**Limits** (enforced in the domain use cases, so every screen, import, sync and backup path gets
them; the fields stop at the same lengths, and going over shows a clear message)

| What | Limit |
| --- | --- |
| Search text and card name | 100 characters |
| Password | 8–32 characters |
| Different cards in one collection | 10 000 (copies of a card count once) |
| Different cards in one card game (all its collections together) | 200 000 |
| Copies of one card | No limit (decided 2026-12-11) |

- Search: trimmed, control characters dropped, empty queries ignored, typing debounced.
- Other typed text gets a length limit and a check too: collection name, profile name and
  surname, email.
- Adding, scanning, restoring a backup or receiving a sync that would go over a collection or game
  limit is refused with a message; more copies of a card already in the collection always fit. A
  restore checks the totals before it changes anything.
- Text read by the scanner is untrusted: set code and collector number must match the game's
  pattern before they are used in a lookup.

**Injection**
- SQL: checked on 2026-12-11 — every database query is a Room `@Query` with bound parameters and
  the migrations are fixed SQL, so typed text never becomes SQL. Rule to keep: no `@RawQuery`, no
  SQL built from strings; a lint check or test fails the build if one appears.
- URL paths: some lookups put a value into the URL path as text (Lorcana and Pokémon set code,
  number and printing id; Magic card id). These values can come from the scanner, a backup or
  sync, so they will be encoded as path segments (or checked against a strict pattern), and
  query parameters keep going through the HTTP client's encoding.
- Spreadsheet formulas: CSV cells starting with `=`, `+`, `-`, `@`, tab or carriage return get a
  leading `'` so a card or collection name can't run as a formula when the file is opened in Excel
  (the XLSX export already writes plain text cells).
- XML: the XLSX writer already escapes markup and drops characters XML can't hold; kept under test.
- Firestore: documents are written as typed fields by id, never as query strings; the security
  rules below also check types and sizes.

**Network**
- HTTPS only: a network security config that forbids clear text traffic.
- Timeouts and a maximum response size on the HTTP client; a failing or slow source can't hang a
  screen.
- Card images load only from the known image hosts (an allow-list in the image loader), since card
  data also arrives through sync and backups.
- JSON from sources and from Firestore is parsed defensively (unknown keys ignored, sizes
  checked); a bad record is skipped, not a crash.

**Files and imports**
- Backup restore: keep the zip-bomb limits; reject entry names with `..` or absolute paths;
  check every field's type and size before it reaches the database.
- Photos are stored only under the app's own folder (the image store already refuses paths
  outside it); exports and backups go only where the user chooses (system file picker).

**Cloud**
- Firestore security rules: each user reaches only `users/{uid}/…`, plus validation of field
  types, string sizes and allowed values, and a cap on document size; rules tests with the
  Firebase emulator.
- Firebase App Check (Play Integrity) so only the real app can call the backend.
- Firebase Auth: email enumeration protection, password policy, re-authentication before
  account deletion (already required).
- The API keys in `google-services.json` restricted to the app's package and signing keys.

**On the device**
- No personal data or card lookups in release logs (strip `Log.d`/`Log.v` with R8, keep the
  lookup log debug-only).
- Keep `allowBackup="false"`; check that no activity, service or provider is exported without
  need; only the CAMERA and INTERNET permissions; the photo picker instead of storage access.
- Local database encryption: decided against (see above).

**Process**
- Android lint security checks as errors in CI; CodeQL (Kotlin) on GitHub; Dependabot for
  dependency updates; a MobSF scan of the release APK before each release.
- A short `SECURITY.md`: how to report a problem, what data the app keeps.

## 6. Play Store publication — last

- **Account**: Google Play Console developer account (one-time fee, identity verification). A new
  personal account must run a **closed test with at least 12 testers for 14 days** before it can
  publish to production.
- **Build**: release Android App Bundle (AAB), signed with an upload key; Play App Signing holds
  the app signing key. Version code and name per release. Firebase gets the SHA-1/SHA-256 of the
  Play signing key so Google sign-in works in the store build.
- **Policies**:
  - Privacy policy page (required: accounts, camera, cloud sync).
  - Data safety form: email, name, birthdate, country, collections and photos; what is synced,
    encrypted in transit, and can be deleted.
  - Account deletion in the app (exists) and through a web link, as Play requires.
  - Content rating questionnaire; target audience and age (the profile asks for a birthdate).
  - No ads; no payments.
- **Intellectual property**: card names and images belong to their publishers. The listing and
  the app say the app is unofficial and not endorsed; follow each publisher's fan content rules;
  don't use logos or card art in the store graphics. Check the listing text with this in mind,
  since this is a common reason for rejection.
- **Store listing** in the 6 languages: title, short and full description, phone screenshots,
  feature graphic (1024 × 500), 512 px icon.
- **Release path**: internal testing → closed testing (the 12 testers) → production, reading the
  pre-launch report and Android vitals at each step. Optionally Crashlytics for crash reports
  (would need its own entry in the data safety form).
- **Checklist** kept in `docs/release.md` for every later release.

## Later

- Value over time (needs price history to be kept).
- Pokémon energy-type icons in charts; translated Pokémon energy types and Pokémon, Lorcana and
  Flesh and Blood rarities.
- Sort choices included in backups and sync.
