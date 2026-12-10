package com.offlinetitans.lifeline

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.offlinetitans.lifeline.background.MeshService
import com.offlinetitans.lifeline.navigation.LifelineNavHost
import com.offlinetitans.lifeline.navigation.Routes
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.Permissions
import com.offlinetitans.lifeline.ui.components.Chip
import com.offlinetitans.lifeline.ui.theme.Brand
import com.offlinetitans.lifeline.ui.theme.LifelineTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LifelineTheme { AppRoot(vm) } }
    }
}

private data class NavItem(val route: String, val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    var permsOk by remember { mutableStateOf(Permissions.meshReady(ctx)) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permsOk = Permissions.meshReady(ctx)
    }
    // Ask once at start-up. Denying location does NOT block SOS creation.
    LaunchedEffect(Unit) {
        if (!Permissions.meshReady(ctx) || !Permissions.hasLocation(ctx)) launcher.launch(Permissions.all())
    }
    // Start the foreground mesh service as soon as it is allowed and enabled.
    LaunchedEffect(permsOk, settings.meshEnabled) {
        if (permsOk && settings.meshEnabled) MeshService.start(ctx)
    }
    LaunchedEffect(Unit) { vm.toasts.collect { snackbar.showSnackbar(it) } }

    val items = listOf(
        NavItem(Routes.HOME, "SOS", Icons.Default.Home),
        NavItem(Routes.NEARBY, "Nearby", Icons.Default.Share),
        NavItem(Routes.HISTORY, "History", Icons.AutoMirrored.Filled.List),
        NavItem(Routes.MAP, "Map", Icons.Default.Place),
        NavItem(Routes.SETTINGS, "Settings", Icons.Default.Settings)
    )
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    Row(Modifier.padding(end = 12.dp)) {
                        if (online) Chip("ONLINE", Brand.Safe) else Chip("OFFLINE", Brand.High)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                items.forEach { item ->
                    NavigationBarItem(
                        selected = route == item.route,
                        onClick = {
                            nav.navigate(item.route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        LifelineNavHost(nav, vm, padding, permsOk) { launcher.launch(Permissions.all()) }
    }
}
