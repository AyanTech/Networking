package ir.ayantech.networking.v2.api

import ir.ayantech.networking.ayanModel.Language
import ir.ayantech.networking.ayanModel.LogLevel
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration

data class AyanApiRequirements(
    val userAgent: String,
    val baseUrl: String,
    val getUserToken: (() -> String)?,
    val pathUrl: String?,
    val timeout: Duration,
    val headers: HashMap<String, String>,
    val stringParameters: Boolean,
    val setNoProxy: Boolean,
    val logLevel: LogLevel,
    val language: Language,
    val followRedirects: Boolean = true,
) {
    private val currentLanguage = AtomicReference(language)
    internal fun getAcceptLanguage(): Language = currentLanguage.get()
    internal fun updateAcceptLanguage(language: Language) {
        currentLanguage.set(language)
    }
}
