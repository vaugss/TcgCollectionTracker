package app.cardvault

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.cardvault.feature.addcard.AddCardScreen
import app.cardvault.feature.collection.CollectionScreen
import app.cardvault.feature.collections.CollectionsScreen

object Routes {
    const val COLLECTIONS = "collections"
    const val COLLECTION = "collection/{collectionId}"
    const val ADD_CARD = "collection/{collectionId}/add"
    const val ARG_COLLECTION_ID = "collectionId"
    fun collection(id: String) = "collection/$id"
    fun addCard(id: String) = "collection/$id/add"
}

@Composable
fun CardVaultNavHost() {
    val nav = rememberNavController()
    val idArg = listOf(navArgument(Routes.ARG_COLLECTION_ID) { type = NavType.StringType })
    NavHost(nav, startDestination = Routes.COLLECTIONS) {
        composable(Routes.COLLECTIONS) {
            CollectionsScreen(onOpen = { nav.navigate(Routes.collection(it)) })
        }
        composable(Routes.COLLECTION, arguments = idArg) { entry ->
            val id = entry.arguments?.getString(Routes.ARG_COLLECTION_ID).orEmpty()
            CollectionScreen(
                onBack = { nav.popBackStack() },
                onAddCard = { nav.navigate(Routes.addCard(id)) },
            )
        }
        composable(Routes.ADD_CARD, arguments = idArg) {
            AddCardScreen(onDone = { nav.popBackStack() })
        }
    }
}
