package com.lirix.app.translations

import android.content.Context
import androidx.compose.runtime.Composable

internal object TranslationRuntime {
    private const val ENGINE = "Google Translate"
    private var shared: MachineTranslationFallback? = null

    /** One per process: the karaoke and the text tab share its work and its cache. */
    @Synchronized fun get(context: Context): MachineTranslationFallback = shared ?: create(context.applicationContext).also { shared = it }

    private fun create(context: Context): MachineTranslationFallback = AutoTranslator(MlKitTranslationBackend(),
        OnlineTranslator.SERVICE?.let(::OnlineTranslator), AndroidTranslationSettings(context), translationCache(context),
        { isNetworkUnmetered(context) }, onDeviceName = ENGINE, notice = MachineTranslationNotice(
            "Компактная сборка содержит ML Kit. SDK может отправлять Google диагностику при запуске приложения, даже если автоматический перевод выключен. Тексты и результаты обрабатываются на устройстве. Google не предоставляет гарантий точности, надёжности, пригодности для конкретной цели или отсутствия нарушений прав в машинном переводе.",
            listOf("Google Translate: справка и условия" to "https://developers.google.com/ml-kit/terms#privacy",
                "Отказ Google от гарантий точности перевода" to "https://docs.cloud.google.com/translate/attribution#disclaimer")))

    @Composable fun Attribution(document: SongTranslation) { if (document.sourceName == ENGINE) GoogleTranslateAttribution() }
}
