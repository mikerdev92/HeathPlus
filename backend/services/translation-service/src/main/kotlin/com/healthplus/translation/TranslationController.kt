package com.healthplus.translation

import com.healthplus.common.api.ApiResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.io.Serializable

data class TranslateRequest(
    @field:NotEmpty @field:Size(max = 100) val texts: List<@Size(max = 5000) String>,
    val from: String? = null,
    @field:NotBlank val to: String,
)

data class TranslateResponse(val texts: List<String>, val to: String) : Serializable

@Service
class TranslationService(private val translator: Translator) {

    /** Identical requests are served from Redis, which cuts cost and latency. */
    @Cacheable(cacheNames = ["translations"], key = "#from + ':' + #to + ':' + #texts.hashCode()")
    fun translate(texts: List<String>, from: String?, to: String): TranslateResponse {
        val target = Language.parse(to)
        return TranslateResponse(translator.translate(texts, from?.let(Language::parse), target), target.code)
    }
}

@RestController
@RequestMapping("/api/translate")
class TranslationController(private val service: TranslationService) {

    @PostMapping
    fun translate(@Valid @RequestBody req: TranslateRequest): ApiResponse<TranslateResponse> =
        ApiResponse.ok(service.translate(req.texts, req.from, req.to))
}
