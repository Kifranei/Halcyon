package com.ella.music.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Help
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.HorizontalSplit
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Mic
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Music2
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.Redo
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Remove1
import top.yukonga.miuix.kmp.icon.symbol.RemoveContact
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.icon.symbol.Save
import top.yukonga.miuix.kmp.icon.symbol.ScreenMirroring
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SearchDevice
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.icon.symbol.Stopwatch
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.icon.symbol.Trim
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.icon.symbol.Unlock
import top.yukonga.miuix.kmp.icon.symbol.Unpin
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector

/**
 * Compatibility accessors for the glass-style HyperOS symbols used throughout Ella.
 *
 * Miuix 0.9.5-rc03 replaced the standalone glass icon artifacts with variable symbols.
 * Materialize them once at the former glass-icon canvas size so existing call sites keep
 * working with ordinary [ImageVector] values.
 */
object EllaIcons {
    val Add: ImageVector get() = imageVector(MiuixIcons.Symbol.Add)
    val Album: ImageVector get() = imageVector(MiuixIcons.Symbol.Album1)
    val ChevronBackward: ImageVector get() = imageVector(MiuixIcons.Symbol.ChevronBackward)
    val ChevronForward: ImageVector get() = imageVector(MiuixIcons.Symbol.ChevronForward)
    val Close: ImageVector get() = imageVector(MiuixIcons.Symbol.Close1)
    val Cloud: ImageVector get() = imageVector(MiuixIcons.Symbol.CloudFill)
    val Community: ImageVector get() = imageVector(MiuixIcons.Symbol.Community)
    val ContactsCircle: ImageVector get() = imageVector(MiuixIcons.Symbol.ContactsCircle)
    val Copy: ImageVector get() = imageVector(MiuixIcons.Symbol.Copy)
    val Delete: ImageVector get() = imageVector(MiuixIcons.Symbol.Delete)
    val Download: ImageVector get() = imageVector(MiuixIcons.Symbol.Download)
    val Edit: ImageVector get() = imageVector(MiuixIcons.Symbol.Edit)
    val FavoriteFill: ImageVector get() = imageVector(MiuixIcons.Symbol.FavoritesFill)
    val FavoriteOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Favorites)
    val File: ImageVector get() = imageVector(MiuixIcons.Symbol.File)
    val Filter: ImageVector get() = imageVector(MiuixIcons.Symbol.Filter)
    val FolderOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Folder)
    val GridView: ImageVector get() = imageVector(MiuixIcons.Symbol.GridView)
    val Help: ImageVector get() = imageVector(MiuixIcons.Symbol.Help)
    val Hide: ImageVector get() = imageVector(MiuixIcons.Symbol.Hide)
    val HomeOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.HomeScreen)
    val HorizontalSplit: ImageVector get() = imageVector(MiuixIcons.Symbol.HorizontalSplit)
    val ImageOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Image)
    val Import: ImageVector get() = imageVector(MiuixIcons.Symbol.Import)
    val Info: ImageVector get() = imageVector(MiuixIcons.Symbol.Info)
    val Link: ImageVector get() = imageVector(MiuixIcons.Symbol.Link)
    val ListView: ImageVector get() = imageVector(MiuixIcons.Symbol.ListView)
    val LockOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Lock)
    val Messages: ImageVector get() = imageVector(MiuixIcons.Symbol.Messages)
    val Mic: ImageVector get() = imageVector(MiuixIcons.Symbol.Mic)
    val More: ImageVector get() = imageVector(MiuixIcons.Symbol.More)
    val Music: ImageVector get() = imageVector(MiuixIcons.Symbol.Music2)
    val Music1: ImageVector get() = imageVector(MiuixIcons.Symbol.Music1)
    val NotesOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Notes)
    val Ok: ImageVector get() = imageVector(MiuixIcons.Symbol.Ok)
    val Pause: ImageVector get() = imageVector(MiuixIcons.Symbol.Pause)
    val Pin: ImageVector get() = imageVector(MiuixIcons.Symbol.Pin)
    val Play: ImageVector get() = imageVector(MiuixIcons.Symbol.Play)
    val Playlist: ImageVector get() = imageVector(MiuixIcons.Symbol.Playlist)
    val Redo: ImageVector get() = imageVector(MiuixIcons.Symbol.Redo)
    val Refresh: ImageVector get() = imageVector(MiuixIcons.Symbol.Refresh)
    val Remove: ImageVector get() = imageVector(MiuixIcons.Symbol.Remove1)
    val RemoveContact: ImageVector get() = imageVector(MiuixIcons.Symbol.RemoveContact)
    val Reset: ImageVector get() = imageVector(MiuixIcons.Symbol.Reset)
    val Save: ImageVector get() = imageVector(MiuixIcons.Symbol.Save)
    val ScreenMirroring: ImageVector get() = imageVector(MiuixIcons.Symbol.ScreenMirroring)
    val Search: ImageVector get() = imageVector(MiuixIcons.Symbol.Search)
    val SearchDevice: ImageVector get() = imageVector(MiuixIcons.Symbol.SearchDevice)
    val SelectAll: ImageVector get() = imageVector(MiuixIcons.Symbol.SelectAll)
    val SettingsOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Settings)
    val Share: ImageVector get() = imageVector(MiuixIcons.Symbol.Share)
    val Show: ImageVector get() = imageVector(MiuixIcons.Symbol.Show)
    val Sort: ImageVector get() = imageVector(MiuixIcons.Symbol.Sort1)
    val Stopwatch: ImageVector get() = imageVector(MiuixIcons.Symbol.Stopwatch)
    val Timer: ImageVector get() = imageVector(MiuixIcons.Symbol.Timer)
    val Trim: ImageVector get() = imageVector(MiuixIcons.Symbol.Trim)
    val Tune: ImageVector get() = imageVector(MiuixIcons.Symbol.Tune)
    val Undo: ImageVector get() = imageVector(MiuixIcons.Symbol.Undo)
    val UnlockOutline: ImageVector get() = imageVector(MiuixIcons.Symbol.Unlock)
    val Unpin: ImageVector get() = imageVector(MiuixIcons.Symbol.Unpin)
    val VolumeUp: ImageVector get() = imageVector(MiuixIcons.Symbol.VolumeUp)
}

private val iconVectorCache = ConcurrentHashMap<VariableSymbol, ImageVector>()

private fun imageVector(symbol: VariableSymbol): ImageVector {
    iconVectorCache[symbol]?.let { return it }
    val imageVector = symbol.toImageVector(defaultSize = 28.dp)
    iconVectorCache.putIfAbsent(symbol, imageVector)
    return imageVector
}
