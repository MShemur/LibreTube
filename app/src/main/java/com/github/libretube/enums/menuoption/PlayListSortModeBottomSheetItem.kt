package com.github.libretube.enums.menuoption

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.github.libretube.R
import com.github.libretube.obj.bottomsheetitem.BottomSheetItem
import com.github.libretube.obj.bottomsheetitem.BottomSheetItemTitle

sealed class PlayListSortModeBottomSheetItem(
    @StringRes titleStringRes: Int,
    @DrawableRes drawableRes: Int?,
) : BottomSheetItem(
    title = BottomSheetItemTitle.StringResource(titleStringRes),
    drawable = drawableRes,
) {
    companion object {
        val entries by lazy {
            listOf(
                LeastRecent,
                MostRecent,
                Duration,
                DurationReversed,
                Alphabetic,
                AlphabeticReversed,
                UploadOldest,
                UploadNewest,
            )
        }
    }

    // fork: these two are the playlist's own order (order of adding), not the upload date
    data object LeastRecent : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.playlist_order,
        drawableRes = R.drawable.ic_sort_by_oldest,
    )

    data object MostRecent : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.playlist_order_reversed,
        drawableRes = R.drawable.ic_sort_by_newest,
    )

    data object Duration : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.duration,
        drawableRes = R.drawable.ic_sort_by_duration,
    )

    data object DurationReversed : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.duration_reversed,
        drawableRes = R.drawable.ic_sort_by_duration_reversed,
    )

    data object Alphabetic : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.alphabetic,
        drawableRes = R.drawable.ic_sort_by_alpha,
    )

    data object AlphabeticReversed : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.alphabetic_reversed,
        drawableRes = R.drawable.ic_sort_by_alpha_reversed,
    )

    // fork: by the video's upload date
    data object UploadOldest : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.upload_date_oldest,
        drawableRes = R.drawable.ic_sort_by_oldest,
    )

    data object UploadNewest : PlayListSortModeBottomSheetItem(
        titleStringRes = R.string.upload_date_newest,
        drawableRes = R.drawable.ic_sort_by_newest,
    )
}
