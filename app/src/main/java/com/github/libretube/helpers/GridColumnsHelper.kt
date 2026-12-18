package com.github.libretube.helpers

import android.content.res.Resources

// fork: adaptive grid ("Auto" = 0) based on the current screen width
object GridColumnsHelper {
    const val AUTO = 0
    private const val MIN_CELL_DP = 265
    private const val MAX_AUTO_COLUMNS = 4

    fun autoColumns(resources: Resources): Int =
        (resources.configuration.screenWidthDp / MIN_CELL_DP).coerceIn(1, MAX_AUTO_COLUMNS)
}
