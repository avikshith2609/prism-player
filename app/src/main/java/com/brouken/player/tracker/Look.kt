package com.brouken.player.tracker

import android.content.Context
import androidx.preference.PreferenceManager

/** The app's colors: Samsung's blue as it comes, or Sand (One UI's color palette from a sand wallpaper). */
object Look {
    /** The key in the settings (a list there too). */
    const val KEY = "appColors"
    const val DEFAULT = "default"
    const val SAND = "sand"

    @JvmStatic
    fun current(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, DEFAULT) ?: DEFAULT

    @JvmStatic
    fun isSand(context: Context): Boolean = current(context) == SAND

    fun set(context: Context, look: String) =
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, look).apply()
}
