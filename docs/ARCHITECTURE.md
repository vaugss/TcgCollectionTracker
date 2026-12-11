# Architecture

TCG Collection Tracker is a single-activity Android app in Kotlin with Jetpack Compose, MVVM and
Hilt. Everything that is not Android-specific lives in the pure-Kotlin `:core:domain` module, so
the rules (stacking, sorting, dashboard figures, scan recognition, sync merging, backup checks)
are unit-tested on the JVM. Each card game is a plug-in module behind the `CardGame` interface.

The diagrams are drawn from the code. Their PlantUML sources are next to the SVGs in
[architecture/](architecture/); see [Regenerating the diagrams](#regenerating-the-diagrams).

- [Modules](#modules)
- [Layers and wiring](#layers-and-wiring)
- [Domain model](#domain-model)
- [Scanning a card](#scanning-a-card)
- [Cloud sync](#cloud-sync)
- [Backup and restore](#backup-and-restore)
- [Where data is kept](#where-data-is-kept)
- [Adding a card game](#adding-a-card-game)

## Modules

`:app` is the only module that knows every other one: it holds the screens, the view models and
the Hilt module that picks an implementation for each interface. `:core:domain` depends on
nothing Android. The Pokémon, Lorcana and Flesh and Blood modules share `:game:common` (an HTTP
client that keeps a minimum gap between requests and backs off after HTTP 429, plus an on-disk
response cache); Magic has its own client tuned to its source's published rate limits.

![Gradle modules](architecture/modules.svg)

## Layers and wiring

Compose screens observe a `StateFlow` from their view model and send it events. View models call
use cases and domain services; these only see interfaces. The implementations live in
`:core:data` (Room, files), `:game:*` (card data and prices), `:backend:firebase` (account and
sync) and `:app` (ML Kit text recognition, DataStore settings).

All of them are bound in `app/.../di/AppModule.kt`. When `app/google-services.json` is missing,
the build sets `BuildConfig.FIREBASE = false` and the module binds `InMemoryAuthService` and
`SyncBackend.None`, so the app runs without any cloud account (see
[firebase-setup.md](firebase-setup.md)).

![Layers](architecture/layers.svg)

## Domain model

A `CardCollection` belongs to one game and holds `OwnedCard` stacks. A stack is identified by its
`StackKey` (collection, printing, language, condition, finish): adding a card with an equal key
raises the quantity instead of adding a row. `Card` is the catalog printing as the game's source
describes it; game-specific fields go into `attributes`. A `CollectionEntry` is what screens show:
the stack, its card and its latest `PriceQuote` per market. Money is kept in minor units with its
currency.

![Domain model](architecture/domain-model.svg)

## Scanning a card

In continuous mode the user photographs one card after another. Each photo is cropped to the
on-screen guide, the card's outline is found (`CardDetector`) and straightened. `CardRecognizer`
reads the name and the info line with OCR in regions given by the game's `CardRecognizerHints`,
looks up the exact printing (set code and number) or the name, collects the name's printings and
ranks them by text; `HashArtMatcher` then reorders them by comparing the photo with each
candidate's image. Lookups go through the source's paced, cached HTTP client. The user confirms
or corrects the match in a popup; the card joins the session list, merged with an equal one.
At the end the list is reviewed and saved: each photo goes to the image store and
`AddCardToCollection` adds to an existing stack or creates one.

![Scan sequence](architecture/scan-sequence.svg)

## Cloud sync

Only when a user is signed in (Firebase build). Every local write marks the row `dirty` with a new
`updated_at`; deletions leave a tombstone. `SyncEngine` watches the number of pending changes,
waits 1.5 s for more, and pushes them in Firestore batches. A snapshot listener brings remote
changes back; for each record `SyncMerge.decide` keeps the later `updatedAt` (last write wins),
with tombstones and `deleted = true` documents making deletions win over older edits. Pushing and
merging share one lock, so they never interleave.

![Sync sequence](architecture/sync-sequence.svg)

## Backup and restore

A backup is a zip with `manifest.json`, `data.json` and the card photos. Restoring first checks
the file, then runs with sync on hold (`SyncEngine.pauseWhile`), so the cloud never sees a
half-restored collection. *Replace* removes the phone's collections first; *Merge* only adds what
is missing. Restored rows are dirty, so the next push uploads them.

![Backup sequence](architecture/backup-sequence.svg)

## Where data is kept

The collections live in Room. A stack keeps its card's catalog data as JSON, so collections
show offline and survive changes at the source. Card photos are WebP files in `filesDir/scans`;
the rows hold their paths. Settings (currency, sort per collection) are in a DataStore. API
answers, candidate images and the Flesh and Blood card list are caches that can be rebuilt.
Firestore mirrors collections and entries per user; prices and photos are not synced.

![Storage](architecture/storage.svg)

## Adding a card game

A game module implements `CardGame` and brings a `CardDataSource` (search, look up by set and
number, list a name's printings), `CardRecognizerHints` (where the name and info line are on the
card, and how to read the info line), `GameTraits` (sort colour and cost, rarity order, dashboard
breakdowns) and, if the source has prices, one or more `PriceBroker`s. `AppModule` registers the
game in the `CardGameRegistry` and its brokers in the broker list; the rest of the app (screens,
scanning, export, dashboards) works from those interfaces.

![Game plug-in](architecture/game-plugin.svg)

| Game | Module | Card data | Prices |
| --- | --- | --- | --- |
| Magic: The Gathering | `:game:mtg` | Scryfall API | Scryfall (TCGplayer USD, Cardmarket EUR) |
| Pokémon TCG | `:game:pokemon` | TCGdex API | TCGdex (TCGplayer USD, Cardmarket EUR) |
| Disney Lorcana | `:game:lorcana` | Lorcast API | Lorcast (USD) |
| Flesh and Blood | `:game:fab` | the-fab-cube card list (GitHub release, on the device) | none |

The app itself does not show these source names to users.

## Regenerating the diagrams

The sources are `docs/architecture/*.puml`, sharing `style.iuml`. Rendering needs Java and a
PlantUML jar at `tools/plantuml/plantuml.jar` (not committed; get it from
[PlantUML releases](https://github.com/plantuml/plantuml/releases), tested with 1.2026.7) or at the
path in `PLANTUML_JAR`. Graphviz is used when `dot` is on the path; otherwise PlantUML's built-in
layout is used. No Python is needed.

```powershell
.\tools\render-diagrams.ps1
```

```sh
./tools/render-diagrams.sh
```

Add `-Png` (PowerShell) or `--png` (sh) to also write PNGs.
