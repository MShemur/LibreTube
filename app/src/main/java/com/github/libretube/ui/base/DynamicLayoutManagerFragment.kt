package com.github.libretube.ui.base

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.annotation.LayoutRes
import androidx.fragment.app.Fragment
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.GridColumnsHelper
import com.github.libretube.helpers.PreferenceHelper

abstract class DynamicLayoutManagerFragment(@LayoutRes layoutResId: Int) : Fragment(layoutResId) {
    abstract fun setLayoutManagers(gridItems: Int)

    private fun getGridItemsCount(orientation: Int): Int {
        val prefKey = when (orientation) {
            Configuration.ORIENTATION_PORTRAIT -> PreferenceKeys.GRID_COLUMNS_PORTRAIT
            else -> PreferenceKeys.GRID_COLUMNS_LANDSCAPE
        }

        // fork: default is "0" = auto, computed from the screen width
        val value = PreferenceHelper.getString(prefKey, GridColumnsHelper.AUTO.toString()).toInt()
        return if (value == GridColumnsHelper.AUTO) GridColumnsHelper.autoColumns(resources) else value
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        setLayoutManagers(getGridItemsCount(newConfig.orientation))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setLayoutManagers(getGridItemsCount(resources.configuration.orientation))
    }
}
