package com.lirix.app.translations

import org.junit.Assert.*
import org.junit.Test

class MlKitLanguagesTest {
    private val backend = MlKitTranslationBackend()

    @Test fun codesOfTheAppBecomeCodesOfTheEngine() {
        assertTrue(backend.version("nb", "ru")!!.endsWith(":no-ru"))
        assertTrue(backend.version("zh-Hant", "ru")!!.endsWith(":zh-ru"))
        assertTrue(backend.version("ka", "zh")!!.endsWith(":ka-zh"))
        assertNull("The engine writes simplified characters only", backend.version("en", "zh-Hant"))
        assertNull(backend.version("ug", "ru"))
        assertNull(backend.version("zh-Hant", "zh"))
    }
}
