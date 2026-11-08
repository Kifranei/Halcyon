package com.ella.music.ui.category

import com.ella.music.ui.components.EllaIcons
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.model.Song
import com.ella.music.ui.components.ArtworkUsage
import com.ella.music.ui.components.DefaultAlbumCover
import com.ella.music.ui.components.FolderOutlineIcon
import com.ella.music.ui.components.SafeCoverImage
import com.ella.music.ui.components.TextWithEndPin
import com.ella.music.ui.components.isAppWallpaperVisible
import com.ella.music.ui.components.rememberSongArtworkState
import com.ella.music.ui.artist.rememberArtistCoverModel
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.MetadataCategoryItem
import com.ella.music.viewmodel.displayNameFor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MetadataCategoryCard(
    type: String,
    item: MetadataCategoryItem,
    sortMode: MetadataCategorySortMode,
    albumArtUri: android.net.Uri?,
    representativeSong: Song? = null,
    loadCoverArt: ((Song) -> Bitmap?)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    isPinned: Boolean = false,
    customList: Boolean = false,
    customCard: Boolean = false,
    customGrid: Boolean = false,
    customAlbumMergeFields: List<String>? = null,
    customCardColumns: Int = 2,
    mainViewModel: MainViewModel? = null,
    artistCoverFolderUri: String = "",
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val coverState = rememberSongArtworkState(
        song = representativeSong,
        albumArtUri = albumArtUri,
        loadCoverArt = loadCoverArt,
        usage = ArtworkUsage.ArtistImage,
        showDefaultWhenMissing = false
    )
    val coverModel: Any? = coverState.model
    val itemDisplayName = item.displayNameFor(type)
    val customAlbumSummary = customAlbumMergeFields?.let { mergeFields ->
        item.customAlbumSortSummary(
            sortMode = sortMode,
            compact = !customList,
            cardStyle = customCard,
            mergeFields = mergeFields
        )
    }

    if (customList) {
        PersonCategoryRow(
            item = item.copy(name = itemDisplayName),
            sortMode = sortMode,
            coverModel = coverModel,
            selectionMode = selectionMode,
            selected = selected,
            isPinned = isPinned,
            squareCover = true,
            compactSummary = true,
            summary = customAlbumSummary,
            onClick = onClick,
            onLongClick = onLongClick
        )
        return
    }

    if (customGrid) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center
            ) {
                if (coverModel != null) {
                    SafeCoverImage(
                        model = coverModel,
                        contentDescription = item.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        sizePx = 384,
                        showDefaultPlaceholder = false
                    )
                } else {
                    DefaultAlbumCover(modifier = Modifier.fillMaxSize())
                }
                if (selectionMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.34f)
                                else Color.Black.copy(alpha = 0.18f)
                            )
                    )
                    SelectionBadge(
                        selected = selected,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextWithEndPin(
                text = itemDisplayName,
                pinned = isPinned,
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = customAlbumSummary ?: item.categorySortSummary(sortMode),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    when (type) {
        "folder" -> {
            FolderCategoryRow(
                item = item,
                sortMode = sortMode,
                coverModel = coverModel,
                selectionMode = selectionMode,
                selected = selected,
                isPinned = isPinned,
                onClick = onClick,
                onLongClick = onLongClick
            )
            return
        }
        "composer", "arranger", "lyricist", "producer" -> {
            val personCoverModel: Any? = if (mainViewModel != null) {
                rememberArtistCoverModel(
                    artistName = item.name,
                    representativeSong = representativeSong,
                    folderLocation = artistCoverFolderUri,
                    mainViewModel = mainViewModel,
                    coversEnabled = true,
                    includeLibraryArtwork = true
                )
            } else {
                coverModel
            }
            PersonCategoryRow(
                item = item,
                sortMode = sortMode,
                coverModel = personCoverModel,
                selectionMode = selectionMode,
                selected = selected,
                isPinned = isPinned,
                onClick = onClick,
                onLongClick = onLongClick
            )
            return
        }
    }

    val wallpaperVisible = isAppWallpaperVisible()
    val cardColor = remember(item.name, wallpaperVisible) {
        item.name.categoryCardColor().copy(alpha = if (wallpaperVisible) 0.62f else 1f)
    }
    val hasCover = coverModel != null
    val useCustomCardStyle = customCard || type == "genre" || type == "year"
    // Custom-category cards size from a per-column-count aspect ratio instead of a fixed
    // height so the grid keeps consistent proportions at any screen width.
    val customCardAspect = when (customCardColumns.coerceIn(1, 4)) {
        1 -> 1040f / 257f
        2 -> 500f / 257f
        3 -> 320f / 257f
        else -> 230f / 257f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (useCustomCardStyle) Modifier.aspectRatio(customCardAspect)
                else Modifier.height(116.dp)
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        cardColor,
                        cardColor.darkenCategoryColor(0.78f)
                    )
                )
            )
            .border(
                width = if (selected) 2.dp else 0.dp,
                color = if (selected) MiuixTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.08f))
        )
        if (coverModel != null) {
            Box(
                modifier = Modifier
                    .align(if (useCustomCardStyle) Alignment.BottomEnd else Alignment.CenterEnd)
                    .padding(end = 2.dp, top = if (useCustomCardStyle) 8.dp else 0.dp)
                    .then(
                        if (useCustomCardStyle) Modifier.fillMaxHeight().aspectRatio(183f / 232f)
                        else Modifier.size(78.dp)
                    )
                    .graphicsLayer {
                        rotationZ = 13f
                        translationX = 16.dp.toPx()
                        translationY = 6.dp.toPx()
                    }
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                SafeCoverImage(
                    model = coverModel,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    sizePx = 220,
                    showDefaultPlaceholder = false
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, cardColor.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.16f))
                        )
                    )
            )
        }
        if (selectionMode) {
            SelectionBadge(
                selected = selected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (useCustomCardStyle) 10.dp else 14.dp,
                    top = 13.dp,
                    end = if (hasCover) 72.dp else 14.dp,
                    bottom = 12.dp
                ),
            // Custom-style cards keep the title and count on adjacent lines instead of spreading
            // them apart, so there is no empty gap between e.g. the year and song count.
            verticalArrangement = if (useCustomCardStyle) Arrangement.Center else Arrangement.SpaceBetween
        ) {
            TextWithEndPin(
                text = itemDisplayName,
                pinned = isPinned,
                fontSize = if (useCustomCardStyle) 14.sp else 16.sp,
                lineHeight = if (useCustomCardStyle) 18.sp else 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = if (useCustomCardStyle) 3 else 2,
                wrapPinWhenNeeded = useCustomCardStyle
            )
            val countSummary = customAlbumSummary ?: when {
                useCustomCardStyle && sortMode.usesSongCountSummary() ->
                    stringResource(R.string.custom_category_count, item.songCount)
                useCustomCardStyle && (sortMode == MetadataCategorySortMode.AlbumCount ||
                    sortMode == MetadataCategorySortMode.AlbumCountAsc) ->
                    stringResource(R.string.custom_category_album_count, item.albumCount)
                else -> item.categorySortSummary(sortMode)
            }
            Text(
                text = countSummary,
                fontSize = if (useCustomCardStyle) 11.sp else 12.sp,
                lineHeight = if (useCustomCardStyle) 14.sp else 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun FolderCategoryRow(
    item: MetadataCategoryItem,
    sortMode: MetadataCategorySortMode,
    coverModel: Any?,
    selectionMode: Boolean,
    selected: Boolean,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (coverModel != null) {
                SafeCoverImage(
                    model = coverModel,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    sizePx = 160,
                    showDefaultPlaceholder = false
                )
            } else {
                FolderOutlineIcon(
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            TextWithEndPin(
                text = item.name.substringAfterLast('/').ifBlank { item.name.ifBlank { stringResource(R.string.folder_root) } },
                pinned = isPinned,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${item.folderSortSummary(sortMode)} · ${item.name}",
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selectionMode) {
            Spacer(modifier = Modifier.size(8.dp))
            SelectionBadge(selected = selected)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PersonCategoryRow(
    item: MetadataCategoryItem,
    sortMode: MetadataCategorySortMode,
    coverModel: Any?,
    selectionMode: Boolean,
    selected: Boolean,
    isPinned: Boolean,
    squareCover: Boolean = false,
    compactSummary: Boolean = false,
    summary: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val coverShape = if (squareCover) RoundedCornerShape(12.dp) else CircleShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(coverShape)
                .background(MiuixTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            if (coverModel != null) {
                SafeCoverImage(
                    model = coverModel,
                    contentDescription = null,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(coverShape),
                    contentScale = ContentScale.Crop,
                    sizePx = 128,
                    showDefaultPlaceholder = false
                )
            } else {
                Icon(
                    imageVector = EllaIcons.Music,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(modifier = Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            TextWithEndPin(
                text = item.name.ifBlank { stringResource(R.string.common_unknown) },
                pinned = isPinned,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = summary ?: item.personSortSummary(sortMode, compactSummary),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selectionMode) {
            Spacer(modifier = Modifier.size(8.dp))
            SelectionBadge(selected = selected)
        }
    }
}

@Composable
private fun SelectionBadge(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(
                if (selected) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.surfaceContainer
            )
            .border(
                width = 1.dp,
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.48f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Text(
                text = "✓",
                color = MiuixTheme.colorScheme.onPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun String.categoryCardColor(): Color {
    val palette = listOf(
        Color(0xFF141414),
        Color(0xFF825A58),
        Color(0xFFA92E4A),
        Color(0xFF626262),
        Color(0xFF352B28),
        Color(0xFF416B8D),
        Color(0xFF28295F),
        Color(0xFF9B463D),
        Color(0xFF6C4E86),
        Color(0xFF2A1024),
        Color(0xFFA88E24),
        Color(0xFF542231),
        Color(0xFF5EA91A)
    )
    val index = (lowercase(Locale.ROOT).hashCode() and Int.MAX_VALUE) % palette.size
    return palette[index]
}

internal fun String.prefersEmbeddedCategoryCardCover(): Boolean =
    this == "folder" || this in PERSON_METADATA_CATEGORY_TYPES

private fun Color.darkenCategoryColor(factor: Float): Color {
    return Color(
        red = red * factor,
        green = green * factor,
        blue = blue * factor,
        alpha = alpha
    )
}
