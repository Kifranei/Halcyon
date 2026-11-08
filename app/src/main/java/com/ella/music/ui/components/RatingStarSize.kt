package com.ella.music.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A five-point star fills much less of its bounding box than a heart does (roughly half
 * versus about seventy percent), so a star drawn at the same height as a neighboring
 * favorite heart reads as visibly smaller (#815). Every rating star in the app is drawn
 * through this relationship so outlined/filled forms and every list, queue, player and
 * playlist badge stay consistent.
 */
internal const val RATING_STAR_SIZE_FACTOR: Float = 1.15f

/** Size of a rating star that should look as large as a favorite heart of [heartSize]. */
internal fun ratingStarSize(heartSize: Dp): Dp = heartSize * RATING_STAR_SIZE_FACTOR

/** Scales a star's previous size by the same factor when no heart sits next to it. */
internal fun Dp.scaledRatingStarSize(): Dp = this * RATING_STAR_SIZE_FACTOR

/**
 * Insets that keep a fixed [targetSize] tap target while letting the star inside it grow by
 * [RATING_STAR_SIZE_FACTOR] over the glyph it used to draw with [previousPadding] on each side.
 */
private fun ratingStarTapPadding(targetSize: Dp, previousPadding: Dp): Dp =
    ((targetSize - (targetSize - previousPadding * 2) * RATING_STAR_SIZE_FACTOR) / 2)
        .coerceAtLeast(0.dp)

/** Padding for the 54.dp stars in the full rating sheet (glyph 44.dp -> ~50.6.dp). */
internal val RatingSheetStarPaddingLarge: Dp = ratingStarTapPadding(54.dp, 5.dp)

/** Padding for the 34.dp stars in the compact metadata rating row (glyph 26.dp -> ~29.9.dp). */
internal val RatingSheetStarPaddingCompact: Dp = ratingStarTapPadding(34.dp, 4.dp)
