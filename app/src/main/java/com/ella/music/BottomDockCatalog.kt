package com.ella.music

import com.ella.music.ui.components.EllaIcons
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ella.music.data.SettingsManager
import com.ella.music.ui.navigation.Screen

/**
 * Single source of truth for both the real bottom dock and its settings preview.
 */
@Composable
internal fun bottomDockTabCatalog(): Map<String, BottomDockTab> = linkedMapOf(
    SettingsManager.BOTTOM_DOCK_ITEM_HOME to BottomDockTab(
        route = Screen.Home.route,
        label = stringResource(R.string.tab_home),
        icon = EllaIcons.HomeOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_LIBRARY to BottomDockTab(
        route = Screen.Library.route,
        label = stringResource(R.string.tab_library),
        icon = EllaIcons.Music1
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_SEARCH to BottomDockTab(
        route = Screen.LibrarySearch.createRoute(),
        label = stringResource(R.string.common_search),
        icon = EllaIcons.Search
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_PLAYLISTS to BottomDockTab(
        route = Screen.Playlists.createRoute(fromDock = true),
        label = stringResource(R.string.category_playlist),
        icon = EllaIcons.NotesOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_FOLDER to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("folder", fromDock = true),
        label = stringResource(R.string.category_folder),
        icon = EllaIcons.FolderOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_FOLDER_TREE to BottomDockTab(
        route = Screen.Folder.createRoute(fromDock = true),
        label = stringResource(R.string.category_folder_tree),
        icon = EllaIcons.FolderOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_FOLDER_PLAYLISTS to BottomDockTab(
        route = Screen.FolderPlaylists.route,
        label = stringResource(R.string.folder_playlist_title),
        icon = EllaIcons.FolderOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_ARTIST to BottomDockTab(
        route = Screen.Artist.createRoute(fromDock = true),
        label = stringResource(R.string.category_artist),
        icon = EllaIcons.ContactsCircle
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_ALBUM to BottomDockTab(
        route = Screen.Album.createRoute(fromDock = true),
        label = stringResource(R.string.category_album),
        icon = EllaIcons.Album
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_SCAN_SETTINGS to BottomDockTab(
        route = Screen.ScanSettings.createRoute(fromDock = true),
        label = stringResource(R.string.folder_scan_settings),
        icon = EllaIcons.SettingsOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_SETTINGS to BottomDockTab(
        route = Screen.Settings.createRoute(fromDock = true),
        label = stringResource(R.string.tab_settings),
        icon = EllaIcons.SettingsOutline
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_YEAR to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("year", fromDock = true),
        label = stringResource(R.string.category_year),
        icon = EllaIcons.Album
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_GENRE to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("genre", fromDock = true),
        label = stringResource(R.string.category_genre),
        icon = EllaIcons.Music
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_COMPOSER to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("composer", fromDock = true),
        label = stringResource(R.string.category_composer),
        icon = EllaIcons.ContactsCircle
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_ARRANGER to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("arranger", fromDock = true),
        label = stringResource(R.string.category_arranger),
        icon = EllaIcons.ContactsCircle
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_LYRICIST to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("lyricist", fromDock = true),
        label = stringResource(R.string.category_lyricist),
        icon = EllaIcons.ContactsCircle
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_PRODUCER to BottomDockTab(
        route = Screen.MetadataCategory.createRoute("producer", fromDock = true),
        label = stringResource(R.string.category_producer),
        icon = EllaIcons.ContactsCircle
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_ANALYTICS to BottomDockTab(
        route = Screen.Analytics.route,
        label = stringResource(R.string.analytics_title),
        icon = com.ella.music.ui.components.AnalyticsTrendIcon
    ),
    SettingsManager.BOTTOM_DOCK_ITEM_LIBRARY_ANALYSIS to BottomDockTab(
        route = Screen.LibraryAnalysis.route,
        label = stringResource(R.string.analytics_library_analysis),
        icon = com.ella.music.ui.components.AnalyticsTrendIcon
    )
)
