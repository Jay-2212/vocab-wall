package com.jaybharti.vocabwall.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The Worker answered 401: the token is missing or wrong. */
class AuthException : IOException("unauthorized")

/** The Worker URL is empty or not an acceptable https:// URL. */
class InvalidUrlException : IOException("invalid worker url")

/** Any other non-2xx response. The message never contains headers or the token. */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Minimal REST client for the Vocab Wall Worker. Never logs requests, headers or the token.
 */
class VocabApi(
    private val settings: SettingsStore,
    private val client: OkHttpClient = defaultClient(),
) {

    /** All words, including known ones, so the Words screen can show both lists. */
    suspend fun fetchWords(): List<WordDto> {
        val (base, token) = credentials()
        val body = execute(get("$base/api/words?limit=1000&include_known=1", token))
        return parseWords(body).words
    }

    suspend fun setKnown(id: Long, known: Boolean) {
        val (base, token) = credentials()
        execute(post("$base/api/words/$id/known", token, "{\"known\":$known}"))
    }

    /**
     * Reports one impression: `POST /api/words/{id}/shown` with `visible_ms` and `shown_at` when given
     * (an older Worker ignores them). Throws IOException on failure.
     */
    suspend fun markShown(id: Long, visibleMs: Long? = null, shownAtMs: Long? = null) {
        val (base, token) = credentials()
        execute(post("$base/api/words/$id/shown", token, shownBody(visibleMs, shownAtMs)))
    }

    /** Checks the given (unsaved) credentials with `GET /api/words?limit=1`; returns the reported count. */
    suspend fun testConnection(url: String, token: String): Result<Int> {
        val base = normalizeBaseUrl(url) ?: return Result.failure(InvalidUrlException())
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return Result.failure(AuthException())
        return try {
            val body = execute(get("$base/api/words?limit=1", cleanToken))
            Result.success(parseWords(body).count)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.failure(e)
        }
    }

    // ---- internals

    private fun credentials(): Pair<String, String> {
        val s = settings.current()
        val base = normalizeBaseUrl(s.workerUrl) ?: throw InvalidUrlException()
        val token = s.token.trim()
        if (token.isEmpty()) throw AuthException()
        return base to token
    }

    private fun get(url: String, token: String): Request =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()

    private fun post(url: String, token: String, json: String): Request =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .post(json.toRequestBody(JSON_MEDIA))
            .build()

    /** Runs on Dispatchers.IO: reading the body is blocking network I/O. */
    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        val response = client.newCall(request).await()
        response.use { r ->
            when {
                r.code == 401 -> throw AuthException()
                !r.isSuccessful -> throw HttpStatusException(r.code)
                else -> r.body?.string() ?: ""
            }
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val LOCAL_HOSTS = setOf("localhost", "10.0.2.2", "127.0.0.1")

        // coerceInputValues: a JSON null for a defaulted field (e.g. "kind": null) becomes its default.
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        /** Longest impression reported to the server. */
        const val MAX_VISIBLE_MS = 86_400_000L

        /** `{"visible_ms": n, "shown_at": "2026-12-23T10:00:00Z"}`; absent values are left out (`{}`). */
        internal fun shownBody(visibleMs: Long?, shownAtMs: Long?): String = buildJsonObject {
            if (visibleMs != null) put("visible_ms", visibleMs.coerceIn(0L, MAX_VISIBLE_MS))
            if (shownAtMs != null) put("shown_at", Instant.ofEpochMilli(shownAtMs).toString())
        }.toString()

        /** Parses the body of `GET /api/words`. Throws [IOException] on malformed JSON. */
        internal fun parseWords(body: String): WordsResponse =
            try {
                json.decodeFromString(WordsResponse.serializer(), body)
            } catch (e: SerializationException) {
                throw IOException("unexpected response")
            } catch (e: IllegalArgumentException) {
                throw IOException("unexpected response")
            }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()

        /**
         * Normalizes a user-typed base URL: trims, adds `https://` when no scheme is given, strips
         * trailing slashes. Requires https unless the host is localhost / 10.0.2.2 / 127.0.0.1.
         * Returns null for anything unusable (blank, other schemes, credentials, query or fragment).
         */
        fun normalizeBaseUrl(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            val schemeEnd = s.indexOf("://")
            if (schemeEnd < 0) {
                s = "https://$s"
            } else {
                val scheme = s.substring(0, schemeEnd).lowercase()
                if (scheme != "https" && scheme != "http") return null
                s = scheme + s.substring(schemeEnd)
            }
            while (s.endsWith("/")) s = s.dropLast(1)

            val parsed = s.toHttpUrlOrNull() ?: return null
            val host = parsed.host.lowercase()
            if (host.isEmpty()) return null
            if (parsed.scheme == "http" && host !in LOCAL_HOSTS) return null
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
            if (parsed.query != null || parsed.fragment != null) return null
            if (s.contains(' ')) return null
            return s
        }
    }
}

/** Suspends on an OkHttp call; cancelling the coroutine cancels the call. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation {
        try {
            cancel()
        } catch (e: Throwable) {
        }
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}
