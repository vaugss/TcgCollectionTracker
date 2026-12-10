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
import app.tcgcollectiontracker.feature.editcard.EditCardScreen
import app.tcgcollectiontracker.feature.scan.ScanScreen

object Routes {
    const val COLLECTIONS = "collections"
    const val COLLECTION = "collection/{collectionId}"
    const val ADD_CARD = "collection/{collectionId}/add"
    const val EDIT_CARD = "collection/{collectionId}/card/{ownedId}/edit"
    const val ARG_COLLECTION_ID = "collectionId"
    const val ARG_OWNED_ID = "ownedId"
    fun collection(id: String) = "collection/$id"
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
        composable(Routes.COLLECTION, arguments = idArg) { entry ->
            val id = entry.arguments?.getString(Routes.ARG_COLLECTION_ID).orEmpty()
            CollectionScreen(
                onBack = { nav.popBackStack() },
                onAddCard = { nav.navigate(Routes.addCard(id)) },
                onScan = { nav.navigate(Routes.scan(id)) },
                onEditCard = { ownedId -> nav.navigate(Routes.editCard(id, ownedId)) },
            )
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
