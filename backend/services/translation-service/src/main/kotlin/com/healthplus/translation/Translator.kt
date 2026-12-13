package com.healthplus.translation

import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import org.springframework.web.client.body

/** Supported languages: English and Simplified Chinese. */
enum class Language(val code: String) {
    EN("en"), ZH("zh-Hans");

    companion object {
        fun parse(value: String): Language = when (value.lowercase()) {
            "en", "en-us", "en-gb" -> EN
            "zh", "zh-cn", "zh-hans" -> ZH
            else -> throw ApiException.badRequest("UNSUPPORTED_LANGUAGE", "Unsupported language: $value")
        }
    }
}

interface Translator {
    fun translate(texts: List<String>, from: Language?, to: Language): List<String>
}

@ConfigurationProperties(prefix = "healthplus.translator")
data class TranslatorProperties(
    val endpoint: String = "https://api.cognitive.microsofttranslator.com",
    val key: String = "",
    val region: String = "",
)

/** Azure AI Translator (REST v3). */
class AzureTranslator(private val props: TranslatorProperties) : Translator {
    private val client = RestClient.builder().baseUrl(props.endpoint).build()

    private data class Item(val text: String)
    private data class Result(val translations: List<Translation>)
    private data class Translation(val text: String, val to: String)

    override fun translate(texts: List<String>, from: Language?, to: Language): List<String> {
        val results = client.post()
            .uri { b ->
                b.path("/translate").queryParam("api-version", "3.0").queryParam("to", to.code)
                    .apply { from?.let { queryParam("from", it.code) } }.build()
            }
            .header("Ocp-Apim-Subscription-Key", props.key)
            .header("Ocp-Apim-Subscription-Region", props.region)
            .contentType(MediaType.APPLICATION_JSON)
            .body(texts.map { Item(it) })
            .retrieve()
            .body<List<Result>>()
            .orEmpty()
        return results.map { it.translations.firstOrNull()?.text.orEmpty() }
    }
}

/** Used locally and in tests when no Azure key is configured. */
class StubTranslator : Translator {
    override fun translate(texts: List<String>, from: Language?, to: Language) = texts.map { "[${to.code}] $it" }
}

@Configuration
class TranslatorConfig {
    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun translator(props: TranslatorProperties): Translator =
        if (props.key.isBlank()) {
            log.warn("AZURE_TRANSLATOR_KEY not set, using StubTranslator")
            StubTranslator()
        } else {
            AzureTranslator(props)
        }
}
