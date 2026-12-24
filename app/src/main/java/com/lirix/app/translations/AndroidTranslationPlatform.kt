package com.lirix.app.translations

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File

/** Stays on this device: the file is not in the backup rules, unlike the language preference. */
internal class AndroidTranslationSettings(context: Context) : TranslationSettings {
    private val store = context.getSharedPreferences("lirix_translation_device", Context.MODE_PRIVATE)
    private val former = context.getSharedPreferences("lirix_translations", Context.MODE_PRIVATE)

    /** Someone who had switched the translation off before version 2 keeps it off. */
    override fun read(name: String): String? = store.getString(name, null) ?: former.all[name]?.toString()

    override fun write(name: String, value: String?) {
        check(store.edit().putString(name, value).commit()) { "Could not store translation preference" }
    }
}

internal fun translationCache(context: Context) = File(context.cacheDir, "machine-translations-v2")

internal fun isNetworkUnmetered(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
