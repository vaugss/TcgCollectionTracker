# TCG Collection Tracker

Android app for tracking trading card collections: Magic: The Gathering, Pokémon TCG, Disney
Lorcana and Flesh and Blood.
Kotlin, Jetpack Compose, MVVM.

## Modules

| Module | Holds |
| --- | --- |
| `app` | Activity, navigation, Hilt wiring, screens and ViewModels |
| `core:domain` | Models, interfaces (`CardGame`, `Card`, `CardDataSource`, `PriceBroker`, `CollectionRepository`, `ImageStore`, `AuthService`, `SyncBackend`, `Exporter`), use cases. Pure Kotlin |
| `core:data` | Room database, `RoomCollectionRepository`, `FileImageStore` |
| `core:ui` | Theme and shared components (card row, flip card) |
| `game:mtg` | Scryfall client, card source, Scryfall price brokers (TCGplayer USD, Cardmarket EUR) |
| `backend:firebase` | `AuthService` on Firebase Auth, with the profile in Firestore. Used when `app/google-services.json` exists; see [docs/firebase-setup.md](docs/firebase-setup.md) |

All implementation choices are made in `app/src/main/kotlin/app/tcgcollectiontracker/di/AppModule.kt`.
Adding a game means a new `game:*` module implementing `CardGame`; adding a price source means a
new `PriceBroker`.

Diagrams of the modules, layers, domain model, scanning, sync, backup and storage are in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Build

Requires JDK 17+ and the Android SDK (API 37).

```
./gradlew test               # unit tests
./gradlew :app:assembleDebug # debug APK
```

## Roadmap

Phases 1–4 are built: foundation, scanning, accounts and data, and more card games with sorting
and dashboards. Next come **secure coding** and then **Play Store publication**. The full plan, with
the decisions taken so far, is in [docs/ROADMAP.md](docs/ROADMAP.md).

Card data and prices from [Scryfall](https://scryfall.com/docs/api). Card images are © Wizards of the Coast.
