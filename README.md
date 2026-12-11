# TCG Collection Tracker

Android app for tracking trading card collections, starting with Magic: The Gathering.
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

1. **Foundation** (this): collections per game, add by search, list with prices, card detail with flip, 6 languages.
2. **Scanning**: CameraX single and binder modes, ML Kit text, art/set-symbol matching, confirm popup.
3. **Accounts and data**: Google and email sign-in, cloud sync, JSON/Excel export, backup and restore.
4. **More games and release**: Pokémon, Flesh and Blood, Lorcana; Play Store.

Card data and prices from [Scryfall](https://scryfall.com/docs/api). Card images are © Wizards of the Coast.
