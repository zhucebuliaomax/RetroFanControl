package com.mmax.retrocontrol.data

import android.content.Context
import androidx.annotation.StringRes
import com.mmax.retrocontrol.R

@StringRes
fun ControlPreset.localizedDefaultLabelRes(): Int? =
    if (hasCustomName) {
        null
    } else {
        when (id) {
            ControlPresetCatalog.DEFAULT_ID -> R.string.preset_default_game
            ControlPresetCatalog.OTHER_APPS_ID -> R.string.preset_default_other_apps
            else -> null
        }
    }

fun ControlPreset.displayName(context: Context): String =
    localizedDefaultLabelRes()?.let(context::getString) ?: name
