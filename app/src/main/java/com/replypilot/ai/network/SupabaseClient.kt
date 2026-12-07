package com.replypilot.ai.network

import com.replypilot.ai.data.SupabaseConfig
import com.replypilot.ai.data.SupabaseConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SupabaseException(message: String, val httpCode: Int = 0) : Exception(message)

/** Minimal Supabase REST + Auth client on top of OkHttp. Calls are cancellable. */
class SupabaseClient(private val configRepo: SupabaseConfigRepository) {

    private val authMutex = Mutex()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

    private fun checkUrl(url: String): String {
        val u = url.trim().trimEnd('/')
        if (!u.startsWith("https://")) throw SupabaseException("Supabase URL অবশ্যই https:// দিয়ে শুরু হতে হবে।")
        return u
    }

    private fun errorText(body: String, code: Int): String {
        val msg = try {
            val o = JSONObject(body)
            o.optString("error_description").ifBlank { o.optString("msg") }
                .ifBlank { o.optString("message") }.ifBlank { o.optString("error") }
        } catch (e: Exception) { "" }
        return "HTTP $code" + if (msg.isNotBlank()) ": $msg" else ""
    }

    private suspend fun authCall(url: String, anonKey: String, grant: String, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val base = checkUrl(url)
            val req = Request.Builder()
                .url("$base/auth/v1/token".toHttpUrl().newBuilder().addQueryParameter("grant_type", grant).build())
                .header("apikey", anonKey)
                .post(body.toString().toRequestBody(jsonType))
                .build()
            http.newCall(req).awaitResponse().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw SupabaseException(errorText(text, r.code), r.code)
                JSONObject(text)
            }
        }

    private suspend fun storeTokens(o: JSONObject) {
        val access = o.optString("access_token")
        val refresh = o.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) throw SupabaseException("লগইন উত্তর ঠিক নয়।")
        val expiresIn = o.optLong("expires_in", 3600L)
        configRepo.saveTokens(access, refresh, System.currentTimeMillis() + expiresIn * 1000L)
    }

    suspend fun signIn(url: String, anonKey: String, email: String, password: String) {
        val o = authCall(url, anonKey, "password", JSONObject().put("email", email.trim()).put("password", password))
        storeTokens(o)
    }

    /** Returns a valid access token, refreshing it when it is about to expire. */
    private suspend fun validToken(force: Boolean = false, staleToken: String = ""): String = authMutex.withLock {
        val cfg = configRepo.current()
        if (!cfg.signedIn) throw SupabaseException("Supabase-এ সাইন ইন করা নেই।")
        val stillGood = cfg.accessToken.isNotBlank() && cfg.expiresAtMs - 60_000L > System.currentTimeMillis()
        // Someone else may already have refreshed after our token was rejected.
        if (stillGood && (!force || cfg.accessToken != staleToken)) return@withLock cfg.accessToken
        try {
            val o = authCall(cfg.url, cfg.anonKey, "refresh_token", JSONObject().put("refresh_token", cfg.refreshToken))
            storeTokens(o)
        } catch (e: SupabaseException) {
            if (e.httpCode == 400 || e.httpCode == 401) {
                configRepo.clearTokens()
                throw SupabaseException("সেশন শেষ — আবার সাইন ইন করুন।", e.httpCode)
            }
            throw e
        }
        configRepo.current().accessToken
    }

    private suspend fun rest(
        method: String,
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        body: String? = null,
        prefer: String? = null
    ): String = withContext(Dispatchers.IO) {
        var token = validToken()
        var retried = false
        while (true) {
            val cfg: SupabaseConfig = configRepo.current()
            val base = checkUrl(cfg.url)
            val b = "$base/rest/v1/$path".toHttpUrl().newBuilder()
            params.forEach { (k, v) -> b.addQueryParameter(k, v) }
            val rb = Request.Builder().url(b.build())
                .header("apikey", cfg.anonKey)
                .header("Authorization", "Bearer $token")
            if (prefer != null) rb.header("Prefer", prefer)
            val payload = body?.toRequestBody(jsonType)
            when (method) {
                "GET" -> rb.get()
                "POST" -> rb.post(payload ?: "".toRequestBody(jsonType))
                "DELETE" -> rb.delete()
                else -> throw IllegalArgumentException(method)
            }
            http.newCall(rb.build()).awaitResponse().use { r ->
                val text = r.body?.string().orEmpty()
                if (r.code == 401 && !retried) {
                    retried = true
                    token = validToken(force = true, staleToken = token)
                } else if (!r.isSuccessful) {
                    throw SupabaseException(errorText(text, r.code), r.code)
                } else {
                    return@withContext text
                }
            }
        }
        ""
    }

    suspend fun select(table: String, params: List<Pair<String, String>> = emptyList()): JSONArray {
        val text = rest("GET", table, listOf("select" to "*") + params)
        return if (text.isBlank()) JSONArray() else JSONArray(text)
    }

    suspend fun upsert(table: String, rows: JSONArray) {
        var i = 0
        while (i < rows.length()) {
            val chunk = JSONArray()
            for (j in i until minOf(i + 100, rows.length())) chunk.put(rows.get(j))
            rest("POST", table, body = chunk.toString(), prefer = "resolution=merge-duplicates,return=minimal")
            i += 100
        }
    }

    suspend fun deleteIds(table: String, ids: List<String>) {
        ids.chunked(50).forEach { part ->
            val list = part.joinToString(",") { "\"" + it.replace("\"", "") + "\"" }
            rest("DELETE", table, params = listOf("id" to "in.($list)"), prefer = "return=minimal")
        }
    }

    suspend fun remoteIds(table: String): List<String> {
        val text = rest("GET", table, listOf("select" to "id"))
        val arr = if (text.isBlank()) JSONArray() else JSONArray(text)
        return List(arr.length()) { arr.getJSONObject(it).optString("id") }
    }

    /** Upsert [rows], then delete remote rows whose id is not in [ids]. */
    suspend fun replaceAll(table: String, rows: JSONArray, ids: List<String>) {
        upsert(table, rows)
        val keep = ids.toSet()
        val stale = remoteIds(table).filter { it !in keep }
        if (stale.isNotEmpty()) deleteIds(table, stale)
    }

    /** True only if the signed-in user is listed in public.shop_owners. */
    suspend fun isOwner(): Boolean {
        val text = rest("POST", "rpc/is_shop_owner", body = "{}")
        return text.trim() == "true"
    }

    companion object {
        private val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
