package xyz.driftingleaves.admin.buildinfo

import android.net.Uri
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.util.UUID

/**
 * 移动端接口分组
 * 为后台共用接口和手机专用接口选择对应的路径前缀。
 */
internal enum class ApiNamespace(val segment: String) {
  ADMIN("admin"),
  MOBILE_ADMIN("mobile-admin")
}

/** 仅为当前账号的后台原文件构造试听地址，禁止将请求头转发到其他站点。 */
internal fun Credential.audioSource(fileId: String): Pair<Uri, Map<String, String>> {
  require(fileId.matches(articleIdPattern) && fileId.toLongOrNull() != null) { "文件 ID 无效" }
  val uri = Uri.parse("$origin/api/v1/admin/files/$fileId/content")
  val headers = mapOf(
    "Authorization" to "Bearer $token",
    "X-Expected-User-Id" to userId,
    "android-allow-cross-domain-redirect" to "0"
  )
  return uri to headers
}

internal const val MAX_AUDIO_BYTES = 128L * 1024 * 1024
private const val MAX_STREAM_DOWNLOAD_BYTES = MAX_AUDIO_BYTES

/** 统一文件选择和缓存使用的音频扩展名，Ogg 容器也可承载 Opus。 */
internal val audioExtensionsByMime = mapOf(
  "audio/mpeg" to "mp3",
  "audio/mp3" to "mp3",
  "audio/wav" to "wav",
  "audio/x-wav" to "wav",
  "audio/ogg" to "ogg",
  "audio/flac" to "flac",
  "audio/x-flac" to "flac",
  "audio/mp4" to "m4a",
  "audio/x-m4a" to "m4a",
  "audio/m4a" to "m4a",
  "audio/aac" to "aac",
  "audio/x-aac" to "aac",
  "audio/opus" to "opus"
)

private const val MAX_TEXT_PREVIEW_BYTES = 1024L * 1024
private const val STREAM_BUFFER_SIZE = 64 * 1024

/** 发起手机接口请求，统一保留状态码、业务错误和重试时间。 */
internal fun request(
  origin: String,
  namespace: ApiNamespace,
  path: String,
  method: String = "GET",
  body: JSONObject? = null,
  credential: Credential? = null,
  headers: Map<String, String> = emptyMap(),
  multipart: ByteArray? = null,
  image: Boolean = false,
  onUploadProgress: ((Int) -> Unit)? = null
): ApiReply {
  val connection = URI("$origin/api/v1/${namespace.segment}$path").toURL().openConnection() as HttpURLConnection
  try {
    // 1. 配置请求方法、超时时间和请求头。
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

    // 2. 按需写入 JSON 或 multipart 请求体。
    if (body != null) {
      connection.doOutput = true
      connection.setRequestProperty("Content-Type", "application/json")
      connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
    }
    if (multipart != null) {
      connection.doOutput = true
      connection.setFixedLengthStreamingMode(multipart.size)
      connection.outputStream.use { out ->
        var offset = 0
        var lastPercentage = 0
        while (offset < multipart.size) {
          val count = minOf(STREAM_BUFFER_SIZE, multipart.size - offset)
          out.write(multipart, offset, count)
          offset += count
          val percentage = (offset.toLong() * 100 / multipart.size).toInt().coerceAtMost(99)
          if (percentage > lastPercentage) {
            onUploadProgress?.invoke(percentage)
            lastPercentage = percentage
          }
        }
      }
      onUploadProgress?.invoke(100)
    }

    // 3. 解析图片二进制响应或统一 JSON 响应包。
    val status = connection.responseCode
    if (image && status == 200) {
      val mime = connection.contentType?.substringBefore(';')
      if (mime !in articleImageExtensions) return ApiReply(502, "INVALID_RESPONSE")
      val bytes = connection.inputStream.use { it.readArticleImage() }
        ?: return ApiReply(502, "INVALID_RESPONSE")
      return ApiReply(200, "OK", ArticleImage(checkNotNull(mime), bytes))
    }
    return readJsonReply(connection, status)
  } catch (_: IOException) {
    return ApiReply(0, "NETWORK")
  } finally {
    connection.disconnect()
  }
}

/** 流式上传文件到后台接口，避免大音频整块载入内存。 */
internal fun streamUpload(
  origin: String,
  path: String,
  credential: Credential,
  fileName: String,
  mimeType: String,
  usage: String?,
  maxBytes: Long,
  sizeBytes: Long?,
  onUploadProgress: (Int) -> Unit,
  openStream: () -> InputStream?
): ApiReply {
  if (sizeBytes != null && sizeBytes > maxBytes) {
    return ApiReply(413, "FILE_TOO_LARGE")
  }
  val boundary = UUID.randomUUID().toString()
  val connection = URI("$origin/api/v1/admin$path").toURL().openConnection() as HttpURLConnection
  try {
    // 1. 建立分块上传连接并组装 multipart 头尾。
    connection.requestMethod = "POST"
    connection.instanceFollowRedirects = false
    connection.useCaches = false
    connection.connectTimeout = 15000
    connection.readTimeout = 180000
    connection.doOutput = true
    connection.setChunkedStreamingMode(STREAM_BUFFER_SIZE)
    connection.setRequestProperty("Accept", "application/json")
    connection.setRequestProperty("Authorization", "Bearer ${credential.token}")
    connection.setRequestProperty("X-Expected-User-Id", credential.userId)
    connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")

    val safeName = fileName.replace("\"", "_").replace("\r", "").replace("\n", "")
    val prefix = buildString {
      if (!usage.isNullOrBlank()) {
        append("--$boundary\r\n")
        append("Content-Disposition: form-data; name=\"usage\"\r\n\r\n")
        append(usage)
        append("\r\n")
      }
      append("--$boundary\r\n")
      append("Content-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\n")
      append("Content-Type: $mimeType\r\n\r\n")
    }
    val suffix = "\r\n--$boundary--\r\n"

    // 2. 分块读取并校验大小上限，超限时中止传输。
    val input = openStream() ?: return ApiReply(400, "INVALID_FILE")
    var exceeded = false
    input.use { stream ->
      connection.outputStream.use { out ->
        out.write(prefix.toByteArray(Charsets.UTF_8))
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var total = 0L
        var lastPercentage = 0
        val expectedSize = sizeBytes?.takeIf { it > 0 }
        while (true) {
          val read = stream.read(buffer)
          if (read <= 0) break
          total += read
          if (total > maxBytes) {
            exceeded = true
            break
          }
          out.write(buffer, 0, read)
          if (expectedSize != null) {
            val percentage = (total * 100 / expectedSize).toInt().coerceAtMost(99)
            if (percentage > lastPercentage) {
              onUploadProgress(percentage)
              lastPercentage = percentage
            }
          }
        }
        if (!exceeded) {
          out.write(suffix.toByteArray(Charsets.UTF_8))
          out.flush()
        }
      }
    }
    if (exceeded) {
      return ApiReply(413, "FILE_TOO_LARGE")
    }

    // 3. 读取服务端 JSON 响应。
    onUploadProgress(100)
    val status = connection.responseCode
    return readJsonReply(connection, status)
  } catch (_: IOException) {
    return ApiReply(0, "NETWORK")
  } finally {
    connection.disconnect()
  }
}

/** 按实际 MIME 和大小流式读取后台原文件到本地缓存，不经过三类图片预览分支。 */
internal fun streamFileToCache(
  origin: String,
  path: String,
  credential: Credential,
  targetDir: File,
  fileId: String
): ApiReply {
  val connection = URI("$origin/api/v1/admin$path").toURL().openConnection() as HttpURLConnection
  try {
    // 1. 发起带凭据的下载请求，非 200 响应直接按错误 JSON 解析。
    connection.requestMethod = "GET"
    connection.instanceFollowRedirects = false
    connection.useCaches = false
    connection.connectTimeout = 15000
    connection.readTimeout = 180000
    connection.setRequestProperty("Accept", "*/*")
    connection.setRequestProperty("Authorization", "Bearer ${credential.token}")
    connection.setRequestProperty("X-Expected-User-Id", credential.userId)

    val status = connection.responseCode
    if (status != 200) {
      return readJsonReply(connection, status)
    }

    // 2. 流式写入缓存目录并限制最大字节数，异常时清理半成品文件。
    val expectedBytes = connection.getHeaderField("Content-Length")?.toLongOrNull()
    if (expectedBytes != null && expectedBytes > MAX_STREAM_DOWNLOAD_BYTES) {
      return ApiReply(413, "DOWNLOAD_TOO_LARGE")
    }
    val rawContentType = connection.contentType ?: "application/octet-stream"
    val mimeType = rawContentType.substringBefore(';').trim().lowercase()
    val ext = extensionForMime(mimeType)
    if (!targetDir.exists()) {
      targetDir.mkdirs()
    }
    val dest = File(targetDir, "$fileId.$ext")
    val partial = File.createTempFile("download-", ".tmp", targetDir)
    var total = 0L
    try {
      connection.inputStream.use { input ->
        partial.outputStream().use { out ->
          val buffer = ByteArray(STREAM_BUFFER_SIZE)
          while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_STREAM_DOWNLOAD_BYTES) {
              return ApiReply(413, "DOWNLOAD_TOO_LARGE")
            }
            out.write(buffer, 0, read)
          }
        }
      }
      if (expectedBytes != null && total != expectedBytes) {
        return ApiReply(502, "DOWNLOAD_INCOMPLETE")
      }
      if (!partial.renameTo(dest)) throw IOException("无法更新文件缓存")
    } finally {
      partial.delete()
    }

    // 3. 对小体积纯文本或 JSON 附带预览文本并返回本地 URI。
    val textPreview = if ((mimeType == "text/plain" || mimeType == "application/json") && total <= MAX_TEXT_PREVIEW_BYTES) {
      dest.readText(Charsets.UTF_8)
    } else {
      null
    }
    val payload = JSONObject()
      .put("localUri", dest.toURI().toString())
      .put("mimeType", mimeType)
      .put("sizeBytes", total.toString())
      .put("textPreview", textPreview ?: JSONObject.NULL)
    return ApiReply(200, "OK", payload)
  } catch (_: SocketTimeoutException) {
    return ApiReply(0, "DOWNLOAD_TIMEOUT")
  } catch (_: IOException) {
    return ApiReply(0, "NETWORK")
  } finally {
    connection.disconnect()
  }
}

/** 解析服务端 JSON 响应包与常用响应头。 */
private fun readJsonReply(connection: HttpURLConnection, status: Int): ApiReply {
  val stream = if (status in 200..299) connection.inputStream else connection.errorStream
  val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
  val envelope = try {
    text?.let(::JSONObject)
  } catch (_: org.json.JSONException) {
    null
  }
  return ApiReply(
    status, envelope?.optString("code", "INVALID_RESPONSE") ?: "INVALID_RESPONSE",
    envelope?.opt("data"),
    connection.getHeaderField("Retry-After")?.toIntOrNull(),
    connection.getHeaderField("Location"),
    envelope?.optString("msg")?.takeIf { status in 400..499 && it.isNotBlank() }
  )
}

/** 根据 MIME 类型映射本地缓存文件扩展名。 */
private fun extensionForMime(mimeType: String): String = when (mimeType) {
  "image/png" -> "png"
  "image/jpeg" -> "jpg"
  "image/webp" -> "webp"
  in audioExtensionsByMime -> audioExtensionsByMime.getValue(mimeType)
  "text/plain" -> "txt"
  "application/json" -> "json"
  else -> if (mimeType.startsWith("image/")) {
    MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
  } else {
    "bin"
  }
}

/**
 * 核实后台请求被拒绝的原因
 * 只有未认证响应才触发本人查询，核验期间不重放原请求，也不向调用方返回本人资料。
 * @param session 发起原请求时使用的凭据
 * @param readMe 查询当前账号的本人接口
 * @return 原响应或仅包含状态码和错误码的核验结果
 */
internal fun ApiReply.verifyAuthentication(
  session: Credential,
  readMe: (Credential) -> ApiReply = { request(it.origin, ApiNamespace.ADMIN, "/me", credential = it) }
): ApiReply {
  if (status != 401 || code != "UNAUTHENTICATED") return this

  val check = readMe(session)
  return when {
    check.endsSession -> ApiReply(check.status, check.code)
    // 本人接口拒绝后台入口时，按原来的会话失效流程清理。
    check.status == 403 && check.code == "FORBIDDEN" -> this
    check.status == 200 && check.code == "OK" -> ApiReply(status, "REQUEST_AUTH_REJECTED")
    else -> ApiReply(status, "SESSION_CHECK_FAILED")
  }
}

/**
 * 文章图片
 * 将读取到的图片字节与对应的媒体类型一同交给预览视图。
 */
internal data class ArticleImage(val mime: String, val bytes: ByteArray)

/**
 * 原生请求结果
 * 保留状态码、业务码和响应数据，供会话核验及页面错误处理使用。
 */
internal data class ApiReply(
  val status: Int,
  val code: String,
  val data: Any? = null,
  val retryAfter: Int? = null,
  val location: String? = null,
  val message: String? = null
) {
  /** 业务权限不足和业务冲突不代表会话失效。 */
  val endsSession: Boolean
    get() = (status == 401 && code == "UNAUTHENTICATED") ||
      (status == 403 && code == "ACCOUNT_DISABLED") ||
      (status == 409 && code == "SESSION_ACCOUNT_CHANGED")

  /** 序列化为返回给 JS 层的 JSON 字符串。 */
  fun publicResult(includeData: Boolean = true) = JSONObject()
    .put("status", status)
    .put("code", code)
    .put("data", if (includeData) data else null)
    .put("retryAfter", retryAfter)
    .put("location", location)
    .put("message", message)
    .toString()
}
