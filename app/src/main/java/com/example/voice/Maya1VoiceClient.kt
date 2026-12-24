package com.example.voice

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class Maya1ConnectionStatus {
    data object NotConfigured : Maya1ConnectionStatus()
    data object Checking : Maya1ConnectionStatus()
    data class Connected(val detail: String) : Maya1ConnectionStatus()
    data class Unavailable(val reason: String) : Maya1ConnectionStatus()
}

data class Maya1AudioResult(
    val audioBytes: ByteArray,
    val mimeType: String
)

/**
 * Fast, pooled HTTP client for:
 *  1) Official Maya Research Cloud TTS API (`https://tts.mayaresearch.ai/v1/tts`) with Bearer key
 *  2) Any self-hosted `maya-research/maya1` server (`/tts`, `/synthesize`, `/generate`)
 *
 * Never fakes a connection or fabricates audio when the backend is unavailable.
 */
class Maya1VoiceClient {

    private val httpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _status = MutableStateFlow<Maya1ConnectionStatus>(Maya1ConnectionStatus.NotConfigured)
    val status: StateFlow<Maya1ConnectionStatus> = _status.asStateFlow()

    fun syncConfiguredState(endpointUrl: String) {
        if (endpointUrl.isBlank()) {
            _status.value = Maya1ConnectionStatus.NotConfigured
        } else if (_status.value is Maya1ConnectionStatus.NotConfigured) {
            _status.value = Maya1ConnectionStatus.Unavailable("Not tested yet")
        }
    }

    private fun isOfficialMayaCloud(url: String): Boolean =
        url.contains("tts.mayaresearch.ai", ignoreCase = true) ||
            url.contains("/v1/tts", ignoreCase = true)

    suspend fun checkHealth(
        rawEndpointUrl: String,
        bearerToken: String = ""
    ): Maya1ConnectionStatus = withContext(Dispatchers.IO) {
        val cleaned = rawEndpointUrl.trim().trimEnd('/')
        if (cleaned.isBlank()) {
            return@withContext Maya1ConnectionStatus.NotConfigured.also { _status.value = it }
        }
        if (!cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            return@withContext Maya1ConnectionStatus.Unavailable("URL must start with http:// or https://")
                .also { _status.value = it }
        }

        _status.value = Maya1ConnectionStatus.Checking

        // Official Maya Research Cloud uses POST /v1/tts with Bearer API key (no GET /health).
        if (isOfficialMayaCloud(cleaned)) {
            if (bearerToken.isBlank()) {
                return@withContext Maya1ConnectionStatus.Unavailable("Maya Research API Key দিন (Bearer Token)")
                    .also { _status.value = it }
            }
            val res = synthesize(
                rawEndpointUrl = cleaned,
                text = "হ্যালো!",
                languageCode = "bn-BD",
                emotionMood = "Happy",
                bearerToken = bearerToken
            )
            return@withContext if (res.isSuccess) {
                Maya1ConnectionStatus.Connected("Connected • Maya Research Cloud (Tarini • 24kHz PCM)")
                    .also { _status.value = it }
            } else {
                val msg = res.exceptionOrNull()?.message ?: "Maya Research API error"
                Maya1ConnectionStatus.Unavailable(msg).also { _status.value = it }
            }
        }

        val healthUrl = when {
            cleaned.endsWith("/health", ignoreCase = true) -> cleaned
            cleaned.endsWith("/tts", ignoreCase = true) -> cleaned.removeSuffix("/tts") + "/health"
            cleaned.endsWith("/synthesize", ignoreCase = true) -> cleaned.removeSuffix("/synthesize") + "/health"
            else -> "$cleaned/health"
        }

        try {
            val reqBuilder = Request.Builder()
                .url(healthUrl)
                .get()
                .header("Accept", "application/json")
            if (bearerToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val result = if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty().take(240)
                    val info = runCatching {
                        val j = JSONObject(body)
                        val model = j.optString("model").ifBlank { MODEL_ID }
                        val decoder = j.optString("audio_decoder").ifBlank { DECODER_ID }
                        "Connected • $model / $decoder"
                    }.getOrDefault("Connected (HTTP ${resp.code})")
                    Maya1ConnectionStatus.Connected(info)
                } else {
                    Maya1ConnectionStatus.Unavailable("Backend responded HTTP ${resp.code}")
                }
                _status.value = result
                result
            }
        } catch (e: Exception) {
            val res = Maya1ConnectionStatus.Unavailable(e.localizedMessage ?: e.message ?: "Unreachable")
            _status.value = res
            res
        }
    }

    suspend fun synthesize(
        rawEndpointUrl: String,
        text: String,
        languageCode: String = "bn-BD",
        emotionMood: String = "Happy",
        bearerToken: String = "",
        voiceName: String = "Tarini"
    ): Result<Maya1AudioResult> = withContext(Dispatchers.IO) {
        val cleaned = rawEndpointUrl.trim().trimEnd('/')
        if (cleaned.isBlank()) {
            _status.value = Maya1ConnectionStatus.NotConfigured
            return@withContext Result.failure(IllegalStateException("Maya-1 backend URL is not configured."))
        }
        if (!cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            val reason = "Invalid Maya-1 backend URL"
            _status.value = Maya1ConnectionStatus.Unavailable(reason)
            return@withContext Result.failure(IllegalArgumentException(reason))
        }

        val officialCloud = isOfficialMayaCloud(cleaned)
        val synthUrl = when {
            officialCloud -> if (cleaned.endsWith("/v1/tts", ignoreCase = true)) cleaned else "$cleaned/v1/tts"
            cleaned.endsWith("/tts", ignoreCase = true) ||
                cleaned.endsWith("/synthesize", ignoreCase = true) ||
                cleaned.endsWith("/generate", ignoreCase = true) -> cleaned
            else -> "$cleaned/tts"
        }

        try {
            val hasBengali = Regex("[\\u0980-\\u09FF]").containsMatchIn(text)
            val hasLatin = Regex("[A-Za-z]").containsMatchIn(text)
            val payload = if (officialCloud) {
                // Official Maya Research Cloud schema (omit language on mixed BN+EN for seamless code-switching)
                JSONObject().apply {
                    put("model", CLOUD_MODEL_NAME)
                    put("voice", voiceName.ifBlank { "Tarini" })
                    if (!(hasBengali && hasLatin)) {
                        put("language", languageCode.substringBefore("-").ifBlank { "bn" })
                    }
                    put("text", text)
                }.toString()
            } else {
                // Self-hosted maya-research/maya1 + snac_24khz schema
                JSONObject().apply {
                    put("model", MODEL_ID)
                    put("audio_decoder", DECODER_ID)
                    put("text", text)
                    put("language", languageCode.substringBefore("-").ifBlank { "bn" })
                    put("locale", languageCode)
                    put("emotion", emotionMood.lowercase())
                    put("sample_rate", 24000)
                    put("format", "wav")
                }.toString()
            }

            val reqBuilder = Request.Builder()
                .url(synthUrl)
                .post(payload.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .header("Accept", if (officialCloud) "audio/pcm, audio/wav, application/octet-stream, application/json" else "audio/wav, audio/mpeg, audio/ogg, application/json")
            if (bearerToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty().take(120)
                    val reason = "HTTP ${resp.code} $errBody".trim()
                    _status.value = Maya1ConnectionStatus.Unavailable(reason)
                    return@withContext Result.failure(IllegalStateException(reason))
                }

                val contentType = (resp.header("Content-Type") ?: if (officialCloud) "audio/pcm" else "audio/wav").lowercase()
                val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                if (rawBytes.size > 8 * 1024 * 1024) {
                    throw IllegalStateException("Audio response too large (>8 MB)")
                }

                val result = if (contentType.contains("json")) {
                    val json = JSONObject(rawBytes.toString(Charsets.UTF_8))
                    val b64 = listOf("audio_base64", "audio", "wav_base64", "data")
                        .firstNotNullOfOrNull { k -> json.optString(k).takeIf { it.isNotBlank() } }
                        ?: throw IllegalStateException("JSON response missing audio_base64")
                    val mime = json.optString("mime_type").ifBlank { "audio/wav" }
                    Maya1AudioResult(Base64.decode(b64, Base64.DEFAULT), mime)
                } else {
                    val effectiveMime = if (officialCloud && contentType.contains("octet-stream")) {
                        "audio/L16;codec=pcm;rate=24000"
                    } else {
                        contentType.substringBefore(";").trim()
                    }
                    Maya1AudioResult(rawBytes, effectiveMime)
                }

                if (result.audioBytes.isEmpty()) {
                    val reason = "Backend returned empty audio"
                    _status.value = Maya1ConnectionStatus.Unavailable(reason)
                    return@withContext Result.failure(IllegalStateException(reason))
                }

                _status.value = Maya1ConnectionStatus.Connected(
                    if (officialCloud) "Active • Maya Research Cloud (Tarini)" else "Active • $MODEL_ID / $DECODER_ID"
                )
                Result.success(result)
            }
        } catch (e: Exception) {
            val reason = e.localizedMessage ?: e.message ?: "Maya-1 backend unreachable"
            _status.value = Maya1ConnectionStatus.Unavailable(reason)
            Result.failure(e)
        }
    }

    companion object {
        const val OFFICIAL_CLOUD_URL = "https://tts.mayaresearch.ai/v1/tts"
        const val CLOUD_MODEL_NAME = "Maya Calyx"
        const val MODEL_ID = "maya-research/maya1"
        const val DECODER_ID = "hubertsiuzdak/snac_24khz"
    }
}
