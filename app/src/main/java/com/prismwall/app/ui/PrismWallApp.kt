package com.prismwall.app.ui

import android.widget.Toast
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.prismwall.app.R
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.ui.screens.AlbumDetailScreen
import com.prismwall.app.ui.screens.AlbumsScreen
import com.prismwall.app.ui.screens.DashboardScreen
import com.prismwall.app.ui.screens.RulesScreen
import com.prismwall.app.ui.screens.SettingsScreen
import com.prismwall.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.flow.collectLatest

private enum class TopDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector
) {
    HOME("home", R.string.nav_home, Icons.Rounded.Home),
    ALBUMS("albums", R.string.nav_albums, Icons.Rounded.PhotoLibrary),
    RULES("rules", R.string.nav_rules, Icons.Rounded.AutoMode),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrismWallApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val activeWallpaper by viewModel.activeWallpaper.collectAsState()
    val isLiveWallpaperActive by viewModel.isLiveWallpaperActive.collectAsState()
    val isBatteryUnrestricted by viewModel.isBatteryUnrestricted.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val openLiveWallpaperPicker: () -> Unit = {
        runCatching {
            context.startActivity(viewModel.buildLiveWallpaperPickerIntent())
        }.onFailure {
            runCatching {
                context.startActivity(viewModel.buildFallbackLiveWallpaperIntent())
            }.onFailure {
                Toast.makeText(context, R.string.error_no_live_picker, Toast.LENGTH_LONG).show()
            }
        }
    }

    val requestBatteryOptimization: () -> Unit = {
        runCatching {
            context.startActivity(viewModel.buildBatteryOptimizationIntent())
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: TopDestination.HOME.route
    val isTopLevel = TopDestination.entries.any { it.route == currentRoute }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Adapts seamlessly between Galaxy Z Fold7 cover screen (~360dp) and unfolded main screen (~750dp)
        val useNavRail = maxWidth >= 600.dp

        LaunchedEffect(useNavRail) {
            viewModel.onAppPostureChanged(
                if (useNavRail) ScreenPosture.EXPANDED_MAIN else ScreenPosture.COMPACT_COVER
            )
        }

        val navigateTop: (TopDestination) -> Unit = { dest ->
            navController.navigate(dest.route) {
                popUpTo(TopDestination.HOME.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        val contentHost: @Composable (Modifier) -> Unit = { mod ->
            NavHost(
                navController = navController,
                startDestination = TopDestination.HOME.route,
                modifier = mod
            ) {
                composable(TopDestination.HOME.route) {
                    DashboardScreen(
                        settings = settings,
                        activeSnapshot = activeWallpaper,
                        albums = albums,
                        isLiveWallpaperActive = isLiveWallpaperActive,
                        isExpandedWidth = useNavRail,
                        onEnableLiveWallpaper = openLiveWallpaperPicker,
                        onNextWallpaper = { viewModel.nextWallpaper() },
                        onPreviousWallpaper = { viewModel.previousWallpaper() },
                        onTogglePause = viewModel::togglePause,
                        onSwitchAlbum = viewModel::switchToAlbum,
                        onOpenAlbums = { navigateTop(TopDestination.ALBUMS) }
                    )
                }

                composable(TopDestination.ALBUMS.route) {
                    AlbumsScreen(
                        albums = albums,
                        isExpandedWidth = useNavRail,
                        onOpenAlbum = { albumId -> navController.navigate("album/$albumId") },
                        onCreateAlbum = viewModel::createAlbum,
                        onRenameAlbum = viewModel::renameAlbum,
                        onSetAlbumEnabled = viewModel::setAlbumEnabled,
                        onSetAlbumScreenTarget = viewModel::setAlbumScreenTarget,
                        onScanAlbumFolders = viewModel::scanAlbumFolders,
                        onDeleteAlbum = viewModel::deleteAlbum
                    )
                }

                composable(
                    route = "album/{albumId}",
                    arguments = listOf(navArgument("albumId") { type = NavType.LongType })
                ) { entry ->
                    val albumId = entry.arguments?.getLong("albumId") ?: return@composable
                    val album by viewModel.observeAlbum(albumId).collectAsState(initial = null)
                    val items by viewModel.observeItemsInAlbum(albumId).collectAsState(initial = emptyList())
                    val folders by viewModel.observeFoldersInAlbum(albumId).collectAsState(initial = emptyList())

                    AlbumDetailScreen(
                        album = album,
                        items = items,
                        folders = folders,
                        currentItemId = activeWallpaper.item?.id ?: -1L,
                        isScanning = isScanning,
                        isExpandedWidth = useNavRail,
                        onBack = { navController.popBackStack() },
                        onAddMediaUris = { uris -> viewModel.addMediaToAlbum(albumId, uris) },
                        onLinkFolder = { uri -> viewModel.linkFolderToAlbum(albumId, uri) },
                        onRemoveFolder = viewModel::removeWatchedFolder,
                        onScanFolders = { viewModel.scanAlbumFolders(albumId) },
                        onSetCurrentItem = viewModel::setCurrentItem,
                        onApplyStatic = viewModel::applyStaticWallpaper,
                        onUpdateItemOverrides = viewModel::updateItemOverrides,
                        onUpdateItemScreenTarget = viewModel::updateItemScreenTarget,
                        onUpdateItemCrops = viewModel::updateItemCrops,
                        onDeleteItems = viewModel::deleteItems
                    )
                }

                composable(TopDestination.RULES.route) {
                    RulesScreen(
                        rules = rules,
                        albums = albums,
                        activeRuleId = activeWallpaper.activeRuleId,
                        onSaveRule = viewModel::saveRule,
                        onSetRuleEnabled = viewModel::setRuleEnabled,
                        onDeleteRule = viewModel::deleteRule,
                        onGetCurrentLocation = viewModel::getCurrentLocationPair
                    )
                }

                composable(TopDestination.SETTINGS.route) {
                    SettingsScreen(
                        settings = settings,
                        activeSnapshot = activeWallpaper,
                        isBatteryUnrestricted = isBatteryUnrestricted,
                        isScanning = isScanning,
                        onUpdateSettings = viewModel::updateSettings,
                        onScanAllFolders = viewModel::scanAllFolders,
                        onEnableLiveWallpaper = openLiveWallpaperPicker,
                        onRequestBatteryOptimization = requestBatteryOptimization
                    )
                }
            }
        }

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (isTopLevel) {
                    NavigationRail {
                        TopDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = currentRoute == dest.route,
                                onClick = { navigateTop(dest) },
                                icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                label = { Text(stringResource(dest.labelRes)) }
                            )
                        }
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        if (isTopLevel) {
                            val titleRes = TopDestination.entries.firstOrNull { it.route == currentRoute }?.labelRes
                                ?: R.string.app_name
                            TopAppBar(
                                title = {
                                    Text(
                                        if (currentRoute == TopDestination.HOME.route) {
                                            stringResource(R.string.app_name)
                                        } else {
                                            stringResource(titleRes)
                                        }
                                    )
                                }
                            )
                        }
                    }
                ) { padding ->
                    contentHost(Modifier.padding(padding))
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (isTopLevel) {
                        val titleRes = TopDestination.entries.firstOrNull { it.route == currentRoute }?.labelRes
                            ?: R.string.app_name
                        TopAppBar(
                            title = {
                                Text(
                                    if (currentRoute == TopDestination.HOME.route) {
                                        stringResource(R.string.app_name)
                                    } else {
                                        stringResource(titleRes)
                                    }
                                )
                            }
                        )
                    }
                },
                bottomBar = {
                    if (isTopLevel) {
                        NavigationBar {
                            TopDestination.entries.forEach { dest ->
                                NavigationBarItem(
                                    selected = currentRoute == dest.route,
                                    onClick = { navigateTop(dest) },
                                    icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                    label = { Text(stringResource(dest.labelRes)) }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                contentHost(Modifier.padding(padding))
            }
        }
    }
}
