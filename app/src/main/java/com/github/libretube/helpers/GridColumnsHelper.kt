package com.github.libretube.helpers

import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import com.github.libretube.constants.PreferenceKeys

// fork: adaptive grid ("Auto" = 0) based on the current screen width; changes apply live
object GridColumnsHelper {
    const val AUTO = 0
    private const val MIN_CELL_DP = 240
    private const val MAX_AUTO_COLUMNS = 5

    fun autoColumns(resources: Resources): Int =
        (resources.configuration.screenWidthDp / MIN_CELL_DP).coerceIn(1, MAX_AUTO_COLUMNS)

    fun prefKey(orientation: Int): String =
        if (orientation == Configuration.ORIENTATION_PORTRAIT) PreferenceKeys.GRID_COLUMNS_PORTRAIT
        else PreferenceKeys.GRID_COLUMNS_LANDSCAPE

    /** The chosen column count for the current orientation, or [AUTO]. */
    fun chosenColumns(resources: Resources): Int =
        PreferenceHelper.getString(prefKey(resources.configuration.orientation), AUTO.toString())
            .toIntOrNull()?.coerceAtLeast(AUTO) ?: AUTO

    fun isGridKey(key: String?) =
        key == PreferenceKeys.GRID_COLUMNS_PORTRAIT || key == PreferenceKeys.GRID_COLUMNS_LANDSCAPE

    /** Calls [onChange] whenever a grid column setting changes; unregister the returned listener. */
    fun listen(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (isGridKey(key)) onChange()
        }
        PreferenceHelper.settings.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        listener ?: return
        PreferenceHelper.settings.unregisterOnSharedPreferenceChangeListener(listener)
    }
}
