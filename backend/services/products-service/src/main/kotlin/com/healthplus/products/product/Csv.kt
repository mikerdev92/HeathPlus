package com.healthplus.products.product

import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

/**
 * CSV for downloads: UTF-8 with a BOM (so spreadsheets read Chinese), every field quoted, CRLF line ends. A field
 * starting with = + - @ gets a ' in front so spreadsheets do not run it as a formula.
 */
class Csv(header: List<String>) {
    private val out = StringBuilder("\uFEFF")
    var rows = 0
        private set

    init { row(header); rows = 0 }

    fun row(values: List<Any?>): Csv {
        out.append(values.joinToString(",") { cell(it) }).append("\r\n")
        rows++
        return this
    }

    fun bytes(): ByteArray = out.toString().toByteArray(Charsets.UTF_8)

    /** The file as a download named [fileName]. */
    fun response(fileName: String): ResponseEntity<ByteArray> = download(bytes(), fileName)

    companion object {
        /** [bytes] (a CSV) as a download named [fileName]. */
        fun download(bytes: ByteArray, fileName: String): ResponseEntity<ByteArray> = ResponseEntity.ok()
            .contentType(MediaType("text", "csv", Charsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
            .body(bytes)

        fun cell(v: Any?): String {
            val s = when (v) {
                null -> ""
                is java.math.BigDecimal -> v.toPlainString()
                is Boolean -> if (v) "Y" else "N"
                else -> v.toString()
            }
            val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
    }
}
