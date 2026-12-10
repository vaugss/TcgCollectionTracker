package app.cardvault.di

import app.cardvault.domain.usecase.MergeDuplicateCopies
import app.cardvault.data.DataStorePricePreferences
import app.cardvault.domain.pricing.PricePreferences
import kotlinx.coroutines.flow.first
import app.cardvault.domain.usecase.DeleteCollection
import app.cardvault.domain.export.CsvExporter
import android.annotation.SuppressLint
import android.content.Context
import app.cardvault.backend.firebase.FirebaseAuthService
import app.cardvault.domain.account.AuthService
import app.cardvault.domain.account.InMemoryAuthService
import app.cardvault.feature.account.CredentialManagerGoogleSignIn
import app.cardvault.feature.account.GoogleSignIn
import app.cardvault.feature.account.TestGoogleSignIn
import app.cardvault.BuildConfig
import app.cardvault.data.FileImageStore
import app.cardvault.data.RoomCollectionRepository
import app.cardvault.data.db.CardVaultDatabase
import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.game.CardGameRegistry
import app.cardvault.domain.pricing.PriceBroker
import app.cardvault.domain.scan.ArtMatcher
import app.cardvault.domain.scan.CardTextReader
import app.cardvault.domain.scan.HashArtMatcher
import app.cardvault.domain.scan.WholeCardSimilarity
import app.cardvault.feature.scan.CachedCardImageSource
import app.cardvault.feature.scan.EmbeddingSimilarity
import app.cardvault.feature.scan.MlKitCardTextReader
import app.cardvault.domain.storage.ImageStore
import app.cardvault.domain.usecase.AddCardToCollection
import app.cardvault.domain.usecase.EditOwnedCard
import app.cardvault.domain.usecase.RefreshPrices
import app.cardvault.game.mtg.MtgGame
import app.cardvault.game.mtg.ScryfallCardDataSource
import app.cardvault.game.mtg.ScryfallCache
import app.cardvault.game.mtg.ScryfallClient
import app.cardvault.game.mtg.ScryfallPriceBroker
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
    @Provides @Singleton
    fun httpClient(): HttpClient = HttpClient(OkHttp)

    @Provides @Singleton
    fun scryfall(@ApplicationContext context: Context, http: HttpClient): ScryfallClient = ScryfallClient(
        http,
        userAgent = "TcgCollectionTracker/${BuildConfig.VERSION_NAME} (Android)",
        // Scryfall answers are kept for a day, on disk so they outlive the app.
        cache = ScryfallCache(File(context.cacheDir, "scryfall")),
    )

    @Provides @Singleton
    fun games(scryfall: ScryfallClient): CardGameRegistry =
        CardGameRegistry(listOf(MtgGame(ScryfallCardDataSource(scryfall))))

    @Provides @Singleton
    fun priceBrokers(scryfall: ScryfallClient): List<@JvmSuppressWildcards PriceBroker> = listOf(
        ScryfallPriceBroker(scryfall, ScryfallPriceBroker.Market.TCGPLAYER_USD),
        ScryfallPriceBroker(scryfall, ScryfallPriceBroker.Market.CARDMARKET_EUR),
    )

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): CardVaultDatabase = CardVaultDatabase.build(context)

    @Provides @Singleton
    fun collections(db: CardVaultDatabase): CollectionRepository = RoomCollectionRepository(db.collectionDao())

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
    fun csvExporter(repo: CollectionRepository, games: CardGameRegistry, prices: PricePreferences) =
        CsvExporter(repo, games) { prices.currency.first() }

    @Provides @Singleton
    fun pricePreferences(@ApplicationContext context: Context): PricePreferences = DataStorePricePreferences(context)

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
