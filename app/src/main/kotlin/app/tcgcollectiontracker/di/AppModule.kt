package app.tcgcollectiontracker.di

import app.tcgcollectiontracker.NetworkSafety.safeTimeouts
import app.tcgcollectiontracker.NetworkSafety
import app.tcgcollectiontracker.domain.usecase.MergeDuplicateCopies
import app.tcgcollectiontracker.backend.firebase.FirestoreSyncBackend
import app.tcgcollectiontracker.data.RoomSyncStore
import app.tcgcollectiontracker.domain.sync.SyncBackend
import app.tcgcollectiontracker.domain.sync.SyncEngine
import javax.inject.Qualifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import app.tcgcollectiontracker.data.DataStorePricePreferences
import app.tcgcollectiontracker.domain.pricing.PricePreferences
import kotlinx.coroutines.flow.first
import app.tcgcollectiontracker.domain.usecase.DeleteCollection
import app.tcgcollectiontracker.domain.backup.BackupService
import app.tcgcollectiontracker.domain.export.CsvExporter
import app.tcgcollectiontracker.domain.export.Exporter
import app.tcgcollectiontracker.domain.export.JsonExporter
import app.tcgcollectiontracker.domain.export.XlsxExporter
import android.annotation.SuppressLint
import android.content.Context
import app.tcgcollectiontracker.backend.firebase.FirebaseAuthService
import app.tcgcollectiontracker.domain.account.AuthService
import app.tcgcollectiontracker.domain.account.InMemoryAuthService
import app.tcgcollectiontracker.feature.account.CredentialManagerGoogleSignIn
import app.tcgcollectiontracker.feature.account.GoogleSignIn
import app.tcgcollectiontracker.feature.account.TestGoogleSignIn
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.data.FileImageStore
import app.tcgcollectiontracker.data.RoomCollectionRepository
import app.tcgcollectiontracker.data.db.TcgCollectionTrackerDatabase
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import app.tcgcollectiontracker.domain.scan.ArtMatcher
import app.tcgcollectiontracker.domain.scan.CardTextReader
import app.tcgcollectiontracker.domain.scan.HashArtMatcher
import app.tcgcollectiontracker.domain.scan.WholeCardSimilarity
import app.tcgcollectiontracker.feature.scan.CachedCardImageSource
import app.tcgcollectiontracker.feature.scan.EmbeddingSimilarity
import app.tcgcollectiontracker.feature.scan.MlKitCardTextReader
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.AddCardToCollection
import app.tcgcollectiontracker.domain.usecase.EditOwnedCard
import app.tcgcollectiontracker.domain.usecase.RefreshPrices
import app.tcgcollectiontracker.game.common.PacedHttpClient
import app.tcgcollectiontracker.game.common.ResponseCache
import app.tcgcollectiontracker.game.lorcana.LorcanaGame
import app.tcgcollectiontracker.game.lorcana.Lorcast
import app.tcgcollectiontracker.game.lorcana.LorcastCardDataSource
import app.tcgcollectiontracker.game.lorcana.LorcastPriceBroker
import app.tcgcollectiontracker.game.fab.FabCardDataSource
import app.tcgcollectiontracker.game.fab.FabGame
import app.tcgcollectiontracker.game.mtg.MtgGame
import app.tcgcollectiontracker.game.pokemon.PokemonGame
import app.tcgcollectiontracker.game.pokemon.Tcgdex
import app.tcgcollectiontracker.game.pokemon.TcgdexCardDataSource
import app.tcgcollectiontracker.game.pokemon.TcgdexPriceBroker
import app.tcgcollectiontracker.game.mtg.ScryfallCardDataSource
import app.tcgcollectiontracker.game.mtg.ScryfallCache
import app.tcgcollectiontracker.game.mtg.ScryfallClient
import app.tcgcollectiontracker.game.mtg.ScryfallPriceBroker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import java.io.File
import io.ktor.client.engine.okhttp.OkHttp
import javax.inject.Singleton

/**
 * The one place that picks implementations. Adding a game or a price broker means adding it here;
 * screens and use cases only see the interfaces.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    private val USER_AGENT = "TcgCollectionTracker/${BuildConfig.VERSION_NAME} (Android)"

    @Provides @Singleton
    fun httpClient(): HttpClient = HttpClient(OkHttp) {
        engine {
            config { safeTimeouts() }
            addInterceptor(NetworkSafety.responseSize)
        }
    }

    @Provides @Singleton
    fun scryfall(@ApplicationContext context: Context, http: HttpClient): ScryfallClient = ScryfallClient(
        http,
        userAgent = USER_AGENT,
        // Scryfall answers are kept for a day, on disk so they outlive the app.
        cache = ScryfallCache(File(context.cacheDir, "scryfall")),
    )

    @Provides @Singleton
    fun lorcast(@ApplicationContext context: Context, http: HttpClient): LorcastCardDataSource = LorcastCardDataSource(
        PacedHttpClient(
            http, Lorcast.BASE_URL, USER_AGENT, "Lorcast", Lorcast.PACING,
            cache = ResponseCache(File(context.cacheDir, "lorcast")),
        ),
    )

    @Provides @Singleton
    fun tcgdex(@ApplicationContext context: Context, http: HttpClient): TcgdexCardDataSource = TcgdexCardDataSource(
        PacedHttpClient(
            http, Tcgdex.BASE_URL, USER_AGENT, "TCGdex", Tcgdex.PACING,
            cache = ResponseCache(File(context.cacheDir, "tcgdex")),
        ),
    )

    /** The Flesh and Blood card list, downloaded once and kept with the app's files (not in Android's backup: it can be downloaded again). */
    @Provides @Singleton
    fun fab(@ApplicationContext context: Context, http: HttpClient): FabCardDataSource =
        FabCardDataSource(http, USER_AGENT, File(context.noBackupFilesDir, "fab"))

    @Provides @Singleton
    fun games(
        scryfall: ScryfallClient,
        lorcast: LorcastCardDataSource,
        tcgdex: TcgdexCardDataSource,
        fab: FabCardDataSource,
    ): CardGameRegistry = CardGameRegistry(listOf(
        MtgGame(ScryfallCardDataSource(scryfall)),
        PokemonGame(tcgdex),
        FabGame(fab),
        LorcanaGame(lorcast),
    ))

    @Provides @Singleton
    fun priceBrokers(
        scryfall: ScryfallClient,
        lorcast: LorcastCardDataSource,
        tcgdex: TcgdexCardDataSource,
    ): List<@JvmSuppressWildcards PriceBroker> = listOf(
        ScryfallPriceBroker(scryfall, ScryfallPriceBroker.Market.TCGPLAYER_USD),
        ScryfallPriceBroker(scryfall, ScryfallPriceBroker.Market.CARDMARKET_EUR),
        TcgdexPriceBroker(tcgdex, TcgdexPriceBroker.Market.TCGPLAYER_USD),
        TcgdexPriceBroker(tcgdex, TcgdexPriceBroker.Market.CARDMARKET_EUR),
        LorcastPriceBroker(lorcast),
    )

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): TcgCollectionTrackerDatabase = TcgCollectionTrackerDatabase.build(context)

    /** Lives as long as the app: sync and other work that outlasts any screen run here. */
    @Provides @Singleton
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The signed-in account's id, or null. */
    @Provides @Singleton @SignedInUid
    fun signedInUid(auth: AuthService, scope: CoroutineScope): StateFlow<String?> =
        auth.currentUser.map { it?.uid }.stateIn(scope, SharingStarted.Eagerly, null)

    @Provides @Singleton
    fun collections(db: TcgCollectionTrackerDatabase, @SignedInUid uid: StateFlow<String?>): CollectionRepository =
        RoomCollectionRepository(db.collectionDao(), owner = { uid.value })

    @Provides @Singleton
    fun syncBackend(): SyncBackend = if (BuildConfig.FIREBASE) FirestoreSyncBackend() else SyncBackend.None

    @Provides @Singleton
    fun syncEngine(
        db: TcgCollectionTrackerDatabase,
        backend: SyncBackend,
        @SignedInUid uid: StateFlow<String?>,
        repo: CollectionRepository,
        images: ImageStore,
    ): SyncEngine {
        val merge = MergeDuplicateCopies(repo, images)
        return SyncEngine(RoomSyncStore(db), backend, uid, images, afterRemoteChange = { ids -> ids.forEach { merge(it) } })
    }

    @Provides @Singleton
    fun images(@ApplicationContext context: Context): ImageStore = FileImageStore(context)

    @Provides
    fun addCard(repo: CollectionRepository, images: ImageStore) =
        AddCardToCollection(repo, discardImage = { runCatching { images.delete(it) } })

    @Provides
    fun mergeDuplicates(repo: CollectionRepository, images: ImageStore) = MergeDuplicateCopies(repo, images)

    @Provides @Singleton
    fun textReader(): CardTextReader = MlKitCardTextReader()

    @Provides @Singleton
    fun artMatcher(@ApplicationContext context: Context, http: HttpClient): ArtMatcher {
        val images = CachedCardImageSource(context, http)
        // Weights tuned on photo-like scans of 433 printings (see WholeCardSimilarity.Weights):
        // whole-card regions 0.82, the image model 0.13, the art itself 0.05.
        return HashArtMatcher(
            images,
            looks = listOf(
                HashArtMatcher.Look(WholeCardSimilarity(images), 0.82),
                HashArtMatcher.Look(EmbeddingSimilarity(context, images), 0.13),
            ),
            artShare = 0.05,
        )
    }

    @Provides
    fun editCard(repo: CollectionRepository) = EditOwnedCard(repo)

    @Provides
    fun deleteCollection(repo: CollectionRepository, images: ImageStore) = DeleteCollection(repo, images)

    @Provides
    fun backupService(repo: CollectionRepository, images: ImageStore, prices: PricePreferences, sync: SyncEngine) =
        BackupService(repo, images, prices, BuildConfig.VERSION_NAME, exclusive = { restore -> sync.pauseWhile { restore() } })

    /** CSV, Excel and JSON, in the menus' order. */
    @Provides
    fun exporters(repo: CollectionRepository, games: CardGameRegistry, prices: PricePreferences): List<Exporter> = listOf(
        CsvExporter(repo, games) { prices.currency.first() },
        XlsxExporter(repo, games) { prices.currency.first() },
        JsonExporter(repo),
    )

    @Provides @Singleton
    fun pricePreferences(@ApplicationContext context: Context): PricePreferences = DataStorePricePreferences(context)

    @Provides @Singleton
    fun sortPreferences(@ApplicationContext context: Context): app.tcgcollectiontracker.domain.collection.SortPreferences =
        app.tcgcollectiontracker.data.DataStoreSortPreferences(context)

    /**
     * Firebase when the build has its config (BuildConfig.FIREBASE, set from app/google-services.json);
     * otherwise test accounts kept in memory, so the screens still work.
     */
    @Provides @Singleton
    fun auth(): AuthService = if (BuildConfig.FIREBASE) FirebaseAuthService() else InMemoryAuthService()

    @Provides @Singleton
    fun googleSignIn(@ApplicationContext context: Context): GoogleSignIn =
        if (BuildConfig.FIREBASE) CredentialManagerGoogleSignIn(webClientId(context)) else TestGoogleSignIn()

    /**
     * The OAuth web client ID the google-services plugin writes from google-services.json. Looked
     * up by name because the resource only exists in builds that have that file.
     */
    @SuppressLint("DiscouragedApi")
    private fun webClientId(context: Context): String? =
        context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            .takeIf { it != 0 }?.let(context::getString)

    @Provides
    fun refreshPrices(repo: CollectionRepository, brokers: List<@JvmSuppressWildcards PriceBroker>) =
        RefreshPrices(repo, brokers)
}

/** The signed-in account's id (a StateFlow of String?). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SignedInUid
