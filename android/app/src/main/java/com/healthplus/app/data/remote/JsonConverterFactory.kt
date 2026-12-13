package com.healthplus.app.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Converter
import retrofit2.Retrofit
import java.lang.reflect.Type

/**
 * kotlinx.serialization converter for Retrofit 2.6 (the API 19 line). The official converter needs Retrofit 2.9+,
 * which needs OkHttp 3.14+ (API 21).
 */
class JsonConverterFactory(private val json: Json) : Converter.Factory() {
    private val mediaType = MediaType.get("application/json; charset=utf-8")

    override fun responseBodyConverter(type: Type, annotations: Array<out Annotation>, retrofit: Retrofit): Converter<ResponseBody, *> {
        val serializer = json.serializersModule.serializer(type)
        return Converter<ResponseBody, Any?> { body -> body.use { json.decodeFromString(serializer, it.string()) } }
    }

    override fun requestBodyConverter(
        type: Type,
        parameterAnnotations: Array<out Annotation>,
        methodAnnotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<*, RequestBody> {
        val serializer = json.serializersModule.serializer(type)
        return Converter<Any?, RequestBody> { value -> RequestBody.create(mediaType, json.encodeToString(serializer, value)) }
    }
}
