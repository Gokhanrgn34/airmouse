package com.gokhan.airmouse.core

import android.content.Context

/** Bütün ayarlar tek yerde; güncellemede korunur. */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("ayarlar", Context.MODE_PRIVATE)

    fun float(key: String, def: Float) = p.getFloat(key, def)
    fun bool(key: String, def: Boolean) = p.getBoolean(key, def)
    fun int(key: String, def: Int) = p.getInt(key, def)
    fun string(key: String, def: String) = p.getString(key, def) ?: def
    fun set(key: String, v: Float) = p.edit().putFloat(key, v).apply()
    fun set(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()
    fun set(key: String, v: Int) = p.edit().putInt(key, v).apply()
    fun set(key: String, v: String) = p.edit().putString(key, v).apply()
}
