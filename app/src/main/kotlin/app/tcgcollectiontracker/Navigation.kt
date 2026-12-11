package app.tcgcollectiontracker

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.tcgcollectiontracker.feature.account.AccountScreen
import app.tcgcollectiontracker.feature.account.RegisterScreen
import app.tcgcollectiontracker.feature.addcard.AddCardScreen
import app.tcgcollectiontracker.feature.collection.CollectionScreen
import app.tcgcollectiontracker.feature.collections.CollectionsScreen
import app.tcgcollectiontracker.feature.dashboard.DashboardScreen
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.feature.editcard.EditCardScreen
import app.tcgcollectiontracker.feature.scan.ScanScreen

object Routes {
    const val COLLECTIONS = "collections"
    /** A collection; [ARG_CARD] opens one of its cards. */
    const val COLLECTION = "collection/{collectionId}?card={card}"
    const val ADD_CARD = "collection/{collectionId}/add"
    const val EDIT_CARD = "collection/{collectionId}/card/{ownedId}/edit"
    const val ARG_COLLECTION_ID = "collectionId"
    const val ARG_OWNED_ID = "ownedId"
    const val ARG_CARD = "card"
    const val ARG_GAME = "game"
    fun collection(id: String, card: String? = null) = "collection/$id" + (card?.let { "?card=$it" } ?: "")
    const val COLLECTION_DASHBOARD = "collection/{collectionId}/dashboard"
    fun collectionDashboard(id: String) = "collection/$id/dashboard"
    const val GAME_DASHBOARD = "dashboard/{game}"
    fun gameDashboard(game: GameId) = "dashboard/${game.name}"
    fun addCard(id: String) = "collection/$id/add"
    const val SCAN = "collection/{collectionId}/scan"
    fun scan(id: String) = "collection/$id/scan"
    fun editCard(collectionId: String, ownedId: String) = "collection/$collectionId/card/$ownedId/edit"
    const val ACCOUNT = "account"
    const val REGISTER = "account/register"
}

@Composable
fun TcgCollectionTrackerNavHost() {
    val nav = rememberNavController()
    val idArg = listOf(navArgument(Routes.ARG_COLLECTION_ID) { type = NavType.StringType })
    NavHost(nav, startDestination = Routes.COLLECTIONS) {
        composable(Routes.COLLECTIONS) {
            CollectionsScreen(
                onOpen = { nav.navigate(Routes.collection(it)) },
                onGameDashboard = { nav.navigate(Routes.gameDashboard(it)) },
                // Release builds without a backend have no accounts to offer.
                onAccount = if (BuildConfig.ACCOUNTS) ({ nav.navigate(Routes.ACCOUNT) }) else null,
            )
        }
        composable(Routes.ACCOUNT) {
            AccountScreen(onBack = { nav.popBackStack() }, onRegister = { nav.navigate(Routes.REGISTER) })
        }
        composable(Routes.REGISTER) {
            // Registering signs in: back to the account screen, which now shows the profile.
            RegisterScreen(onBack = { nav.popBackStack() }, onDone = { nav.popBackStack(Routes.ACCOUNT, inclusive = false) })
        }
        composable(
            Routes.COLLECTION,
            arguments = idArg + navArgument(Routes.ARG_CARD) { type = NavType.StringType; nullable = true; defaultValue = null },
        ) { entry ->
            val id = entry.arguments?.getString(Routes.ARG_COLLECTION_ID).orEmpty()
            CollectionScreen(
                onBack = { nav.popBackStack() },
                onAddCard = { nav.navigate(Routes.addCard(id)) },
                onScan = { nav.navigate(Routes.scan(id)) },
                onEditCard = { ownedId -> nav.navigate(Routes.editCard(id, ownedId)) },
                onDashboard = { nav.navigate(Routes.collectionDashboard(id)) },
            )
        }
        composable(Routes.COLLECTION_DASHBOARD, arguments = idArg) {
            DashboardScreen(onBack = { nav.popBackStack() }, onOpenCard = { c, card -> nav.navigate(Routes.collection(c, card)) })
        }
        composable(Routes.GAME_DASHBOARD, arguments = listOf(navArgument(Routes.ARG_GAME) { type = NavType.StringType })) {
            DashboardScreen(onBack = { nav.popBackStack() }, onOpenCard = { c, card -> nav.navigate(Routes.collection(c, card)) })
        }
        composable(Routes.ADD_CARD, arguments = idArg) {
            AddCardScreen(onDone = { nav.popBackStack() })
        }
        composable(Routes.SCAN, arguments = idArg) {
            ScanScreen(onBack = { nav.popBackStack() })
        }
        composable(
            Routes.EDIT_CARD,
            arguments = idArg + navArgument(Routes.ARG_OWNED_ID) { type = NavType.StringType },
        ) {
            EditCardScreen(onDone = { nav.popBackStack() })
        }
    }
}
