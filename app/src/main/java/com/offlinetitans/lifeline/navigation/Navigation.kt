package com.offlinetitans.lifeline.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.screens.DetailScreen
import com.offlinetitans.lifeline.ui.screens.HistoryScreen
import com.offlinetitans.lifeline.ui.screens.HomeScreen
import com.offlinetitans.lifeline.ui.screens.MapScreen
import com.offlinetitans.lifeline.ui.screens.NearbyScreen
import com.offlinetitans.lifeline.ui.screens.SettingsScreen

object Routes {
    const val HOME = "home"
    const val NEARBY = "nearby"
    const val HISTORY = "history"
    const val MAP = "map"
    const val SETTINGS = "settings"
    const val DETAIL = "message/{id}"
    fun detail(id: String) = "message/$id"
}

@Composable
fun LifelineNavHost(
    nav: NavHostController,
    vm: MainViewModel,
    padding: PaddingValues,
    meshPermissionsOk: Boolean,
    onRequestPermissions: () -> Unit
) {
    NavHost(nav, startDestination = Routes.HOME, modifier = Modifier.padding(padding)) {
        composable(Routes.HOME) {
            HomeScreen(
                vm, meshPermissionsOk, onRequestPermissions,
                onOpenMessage = { nav.navigate(Routes.detail(it)) },
                onOpenHistory = { nav.navigate(Routes.HISTORY) { launchSingleTop = true } }
            )
        }
        composable(Routes.NEARBY) { NearbyScreen(vm) }
        composable(Routes.HISTORY) { HistoryScreen(vm) { nav.navigate(Routes.detail(it)) } }
        composable(Routes.MAP) { MapScreen(vm) }
        composable(Routes.SETTINGS) { SettingsScreen(vm) }
        composable(Routes.DETAIL, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            DetailScreen(vm, entry.arguments?.getString("id") ?: "")
        }
    }
}
