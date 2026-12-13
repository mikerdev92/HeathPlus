package com.healthplus.translation

import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.boot.context.properties.ConstructorBinding
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.client.RestTemplate
import org.springframework.web.util.UriComponentsBuilder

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

@ConstructorBinding
@ConfigurationProperties(prefix = "healthplus.translator")
data class TranslatorProperties(
    val endpoint: String = "https://api.cognitive.microsofttranslator.com",
    val key: String = "",
    val region: String = "",
)

/** Azure AI Translator (REST v3). */
class AzureTranslator(private val props: TranslatorProperties) : Translator {
    private val client = RestTemplate()

    private data class Item(val text: String)
    private data class Result(val translations: List<Translation> = emptyList())
    private data class Translation(val text: String = "", val to: String = "")

    override fun translate(texts: List<String>, from: Language?, to: Language): List<String> {
        val uri = UriComponentsBuilder.fromHttpUrl(props.endpoint).path("/translate")
            .queryParam("api-version", "3.0").queryParam("to", to.code)
            .apply { from?.let { queryParam("from", it.code) } }
            .build().toUri()
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            set("Ocp-Apim-Subscription-Key", props.key)
            set("Ocp-Apim-Subscription-Region", props.region)
        }
        val results = client.exchange(
            uri, HttpMethod.POST, HttpEntity(texts.map { Item(it) }, headers),
            object : ParameterizedTypeReference<List<Result>>() {},
        ).body.orEmpty()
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
