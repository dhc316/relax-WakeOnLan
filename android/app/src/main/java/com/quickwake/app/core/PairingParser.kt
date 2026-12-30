package com.quickwake.app.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.json.JSONObject
import org.json.JSONTokener

data class PairingPayload(val baseUrl: String, val apiKey: String, val name: String)

object PairingParser {
    fun parse(raw: String): PairingPayload? = try {
        val input = raw.trim()
        if (input.startsWith("{")) {
            val tokens = JSONTokener(input)
            val json = tokens.nextValue() as JSONObject
            require(tokens.nextClean() == '\u0000')
            val key = if (json.isNull("api_key")) json.opt("key") else json.opt("api_key")
            val name = if (json.isNull("name")) "" else json.opt("name") as String
            validated(json.opt("url") as String, key as String, name)
        } else {
            val uri = URI(input)
            require(uri.scheme.equals("relaxwol", true) && uri.rawAuthority.equals("pair", true))
            require(uri.rawPath.isNullOrEmpty() && uri.rawFragment == null)
            val params = mutableMapOf<String, String>()
            for (field in requireNotNull(uri.rawQuery).split('&')) {
                require('=' in field)
                val key = URLDecoder.decode(field.substringBefore('='), "UTF-8")
                val value = URLDecoder.decode(field.substringAfter('='), "UTF-8")
                require(params.put(key, value) == null)
            }
            validated(params.getValue("url"), params.getValue("key"), params["name"].orEmpty())
        }
    } catch (_: Exception) {
        null
    }

    private fun validated(url: String, key: String, name: String): PairingPayload {
        val uri = URI(url)
        require(!uri.rawAuthority.isNullOrEmpty() && '@' !in uri.rawAuthority)
        val base = normalizeBaseUrl(url)
        require(key.isNotEmpty() && key.all { it in '!'..'~' })
        return PairingPayload(base, key, name.trim().ifEmpty { requireNotNull(URI(base).host) })
    }

    fun buildUri(baseUrl: String, apiKey: String, name: String): String {
        val payload = validated(baseUrl, apiKey, name)
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        return "relaxwol://pair?url=${encode(payload.baseUrl)}&key=${encode(payload.apiKey)}&name=${encode(payload.name)}"
    }
}
