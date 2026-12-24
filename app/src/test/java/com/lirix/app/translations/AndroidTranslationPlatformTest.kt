package com.lirix.app.translations

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class AndroidTranslationPlatformTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun reset() {
        for (name in listOf("lirix_translations", "lirix_translation_device")) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun translationIsOnUnlessItWasSwitchedOffBefore() {
        assertNull(AndroidTranslationSettings(context).read("machine_enabled"))
        context.getSharedPreferences("lirix_translations", Context.MODE_PRIVATE).edit().putBoolean("machine_enabled", false).commit()
        assertEquals("false", AndroidTranslationSettings(context).read("machine_enabled"))
        AndroidTranslationSettings(context).write("machine_enabled", "true")
        assertEquals("true", AndroidTranslationSettings(context).read("machine_enabled"))
    }

    @Test fun consentStaysOutOfTheBackedUpPreferences() {
        AndroidTranslationSettings(context).write("online_allowed", "true")
        assertFalse(context.getSharedPreferences("lirix_translations", Context.MODE_PRIVATE).contains("online_allowed"))
    }

    @Test fun onlyAValidatedUnmeteredNetworkIsFree() {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun network(vararg capabilities: Int) {
            val network = ShadowNetworkCapabilities.newInstance()
            capabilities.forEach { shadowOf(network).addCapability(it) }
            shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, network)
        }
        network(NetworkCapabilities.NET_CAPABILITY_NOT_METERED, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        assertTrue(isNetworkUnmetered(context))
        network(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        assertFalse(isNetworkUnmetered(context))
        network(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        assertFalse(isNetworkUnmetered(context))
    }
}
