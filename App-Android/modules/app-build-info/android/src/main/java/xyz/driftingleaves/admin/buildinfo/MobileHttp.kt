package xyz.driftingleaves.admin.buildinfo

import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** 发起手机接口请求，统一保留状态码、业务错误、版本和重试时间。 */
internal fun request(
  origin: String,
  path: String,
  method: String = "GET",
  body: JSONObject? = null,
  credential: Credential? = null,
  headers: Map<String, String> = emptyMap(),
  multipart: ByteArray? = null,
  image: Boolean = false
): ApiReply {
  val connection = URI("$origin/api/v1/mobile-admin$path").toURL().openConnection() as HttpURLConnection
  try {
    connection.requestMethod = method
    connection.instanceFollowRedirects = false
    connection.useCaches = false
    val connectTimeout = when {
      path == "/summary" -> 5000
      multipart != null || image -> 15000
      else -> 10000
    }
    val readTimeout = when {
      path == "/summary" -> 8000
      multipart != null -> 120000
      image -> 30000
      else -> 15000
    }
    connection.connectTimeout = connectTimeout
    connection.readTimeout = readTimeout
    connection.setRequestProperty("Accept", if (image) "image/png,image/jpeg,image/webp,application/json" else "application/json")
    if (credential != null) {
      connection.setRequestProperty("Authorization", "Bearer ${credential.token}")
      connection.setRequestProperty("X-Expected-User-Id", credential.userId)
    }
    headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
    if (body != null) {
      connection.doOutput = true
      connection.setRequestProperty("Content-Type", "application/json")
      connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
    }
    if (multipart != null) {
      connection.doOutput = true
      connection.setFixedLengthStreamingMode(multipart.size)
      connection.outputStream.use { it.write(multipart) }
    }
    val status = connection.responseCode
    if (image && status == 200) {
      val mime = connection.contentType?.substringBefore(';')
      if (mime !in articleImageExtensions) return ApiReply(502, "INVALID_RESPONSE")
      val bytes = connection.inputStream.use { it.readArticleImage() }
        ?: return ApiReply(502, "INVALID_RESPONSE")
      return ApiReply(200, "OK", "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}")
    }
    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    val envelope = try {
      text?.let(::JSONObject)
    } catch (_: org.json.JSONException) {
      null
    }
    return ApiReply(
      status, envelope?.optString("code", "INVALID_RESPONSE") ?: "INVALID_RESPONSE",
      envelope?.opt("data"), connection.getHeaderField("X-Revision"),
      connection.getHeaderField("Retry-After")?.toIntOrNull()
    )
  } catch (_: IOException) {
    return ApiReply(0, "NETWORK")
  } finally {
    connection.disconnect()
  }
}

internal data class ApiReply(
  val status: Int,
  val code: String,
  val data: Any? = null,
  val revision: String? = null,
  val retryAfter: Int? = null
) {
  fun publicResult(includeData: Boolean = true) = JSONObject()
    .put("status", status)
    .put("code", code)
    .put("data", if (includeData) data else null)
    .put("revision", revision)
    .put("retryAfter", retryAfter)
    .toString()
}
