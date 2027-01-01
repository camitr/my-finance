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

    var readSms: Boolean
        get() = store.getBoolean("readSms", false)
        set(value) = store.edit().putBoolean("readSms", value).apply()

    /** When the inbox was last checked. */
    var smsChecked: Long
        get() = store.getLong("smsChecked", 0)
        set(value) = store.edit().putLong("smsChecked", value).apply()

    /** The day on which old messages were last compared with entries. */
    var learned: String?
        get() = store.getString("learned", null)
        set(value) = store.edit().putString("learned", value).apply()

    var readApps: Boolean
        get() = store.getBoolean("readApps", false)
        set(value) = store.edit().putBoolean("readApps", value).apply()

    /** Packages whose notifications may be read. */
    var apps: Set<String>
        get() = store.getStringSet("apps", null).orEmpty().toSet()
        set(value) = store.edit().putStringSet("apps", value).apply()

    /** The month in which tidying up was last looked at. */
    var tidied: String?
        get() = store.getString("tidied", null)
        set(value) = store.edit().putString("tidied", value).apply()
}
