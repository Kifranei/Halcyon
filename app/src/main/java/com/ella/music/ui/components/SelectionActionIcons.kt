package com.ella.music.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.ella.music.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PlayNextActionIcon(
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier.size(27.dp)
) {
    Icon(
        painter = painterResource(R.drawable.ic_play_next_add),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier
    )
}

@Composable
internal fun AddToPlaylistActionIcon(
    contentDescription: String,
    tint: Color,
    modifier: Modifier = Modifier.size(27.dp)
) {
    Icon(
        painter = painterResource(R.drawable.ic_playlist_add),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier
    )
}

/** Sits immediately before play-next on song and category multi-select bars (#771). */
@Composable
internal fun SelectionBatchEditButton(
    onClick: () -> Unit,
    tint: Color = MiuixTheme.colorScheme.primary,
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = ActionMenuCommonIcons.edit,
            contentDescription = stringResource(R.string.category_batch_edit),
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * Canonical icon-button set for song multi-selection toolbars, in fixed order:
 * download → batch-edit → play-next → add-to-playlist → delete. Pass null for
 * slots the screen does not offer.
 */
@Composable
internal fun SelectionActionButtons(
    tint: Color = MiuixTheme.colorScheme.primary,
    onDownload: (() -> Unit)? = null,
    onBatchEdit: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    if (onDownload != null) {
        IconButton(onClick = onDownload) {
            Icon(
                imageVector = EllaIcons.Download,
                contentDescription = stringResource(R.string.library_cache_to_local),
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
    if (onBatchEdit != null) SelectionBatchEditButton(onClick = onBatchEdit, tint = tint)
    if (onPlayNext != null) {
        IconButton(onClick = onPlayNext) {
            PlayNextActionIcon(
                contentDescription = stringResource(R.string.song_more_play_next),
                tint = tint
            )
        }
    }
    if (onAddToPlaylist != null) {
        IconButton(onClick = onAddToPlaylist) {
            AddToPlaylistActionIcon(
                contentDescription = stringResource(R.string.player_add_to_playlist),
                tint = tint
            )
        }
    }
    if (onDelete != null) {
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = EllaIcons.Delete,
                contentDescription = stringResource(R.string.common_delete),
                tint = Color(0xFFE5484D),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** Runs [action] with the non-empty selection, or shows the select-songs-first toast. */
internal fun withSelectedSongs(context: Context, songs: List<com.ella.music.data.model.Song>, action: (List<com.ella.music.data.model.Song>) -> Unit) {
    if (songs.isEmpty()) {
        context.toast(R.string.library_select_songs_first)
    } else {
        action(songs)
    }
}

/** Short [Toast.makeText] shorthand: `context.toast(R.string.x)` / `context.toast(text)`. */
fun Context.toast(resId: Int, duration: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, resId, duration).show()
}

fun Context.toast(text: CharSequence, duration: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, text, duration).show()
}
