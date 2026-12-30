package io.github.camitr.myfinance

import android.content.Context

/** Choices kept on this phone. They are not part of a backup. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: String?
        get() = store.getString("theme", null)
        set(value) = store.edit().putString("theme", value).apply()

    var lock: Boolean
        get() = store.getBoolean("lock", false)
        set(value) = store.edit().putBoolean("lock", value).apply()

    var widgetAmounts: Boolean
        get() = store.getBoolean("widgetAmounts", true)
        set(value) = store.edit().putBoolean("widgetAmounts", value).apply()
}
