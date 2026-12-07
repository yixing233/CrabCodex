package dev.codex.android

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class RuntimeExceptionWithStatus(val status: Int, message: String, val payload: JSONObject) : IOException(message)

class RuntimeClient(private val token: String) {
    private val client = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS).build()

    suspend fun request(path: String, body: JSONObject? = null): JSONObject = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url("http://127.0.0.1:43127$path")
            .header("Authorization", "Bearer $token").apply {
                if (body != null) post(body.toString().toRequestBody("application/json".toMediaType()))
            }.build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val data = JSONObject(it.body.string())
                        if (!it.isSuccessful) throw RuntimeExceptionWithStatus(it.code,
                            data.optJSONObject("error")?.string("message") ?: "HTTP ${it.code}", data)
                        if (continuation.isActive) continuation.resume(data)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            }
        })
    }

    suspend fun rpc(method: String, params: JSONObject = JSONObject()): JSONObject =
        request("/rpc", json("method" to method, "params" to params)).optJSONObject("result") ?: JSONObject()
}
