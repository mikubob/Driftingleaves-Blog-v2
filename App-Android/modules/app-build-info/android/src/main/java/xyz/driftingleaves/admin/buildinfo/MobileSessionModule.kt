package xyz.driftingleaves.admin.buildinfo

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import expo.modules.kotlin.Promise
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.UUID

/** 向 JS 层提供手机端会话管理、后台接口代理、文件上传下载、音频试听与小组件控制能力。 */
class MobileSessionModule : Module() {
  private lateinit var articleImagePicker: AppContextActivityResultLauncher<String, Uri?>
  private lateinit var adminFilePicker: AppContextActivityResultLauncher<Array<String>, Uri?>
  private val audioHandler = Handler(Looper.getMainLooper())
  private var preview: AudioPreview? = null
  @Volatile
  private var activeAudioSource: String? = null
  @Volatile
  private var destroyed = false

  override fun definition() = ModuleDefinition {
    Name("MobileSession")
    Events("onUploadProgress", "onAudioEnded")

    OnDestroy {
      destroyed = true
      audioHandler.post { preview?.finish() }
    }

    RegisterActivityContracts {
      articleImagePicker = registerForActivityResult(object : AppContextActivityResultContract<String, Uri?> {
        override fun createIntent(context: Context, input: String) = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
          addCategory(Intent.CATEGORY_OPENABLE)
          type = input
          putExtra(Intent.EXTRA_MIME_TYPES, articleImageExtensions.keys.toTypedArray())
        }

        override fun parseResult(input: String, resultCode: Int, intent: Intent?): Uri? =
          if (resultCode == Activity.RESULT_OK) intent?.data else null
      })

      adminFilePicker = registerForActivityResult(object : AppContextActivityResultContract<Array<String>, Uri?> {
        override fun createIntent(context: Context, input: Array<String>) = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
          addCategory(Intent.CATEGORY_OPENABLE)
          type = "*/*"
          if (input.isNotEmpty() && !(input.size == 1 && input[0] == "*/*")) {
            putExtra(Intent.EXTRA_MIME_TYPES, input)
          }
        }

        override fun parseResult(input: Array<String>, resultCode: Int, intent: Intent?): Uri? =
          if (resultCode == Activity.RESULT_OK) intent?.data else null
      })
    }

    Function("takeColdWidgetTarget") {
      ReviewWidgetEntryActivity.takeColdTarget()
    }

    Function("widgetPlacement") {
      ReviewWidget.placement(context())
    }

    AsyncFunction("requestWidgetPin") {
      ReviewWidget.requestPin(context())
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("identity") Coroutine { baseUrl: String, developmentHost: String? ->
      withContext(Dispatchers.IO) {
        val context = context()
        ReviewWidgetEntryActivity.setDevelopmentHost(context, developmentHost)
        val origin = origin(context, baseUrl)
        val state = MobileCredentials.load(context, origin)
        mapOf("generation" to state.generation, "userId" to state.session?.userId)
      }
    }

    AsyncFunction("captcha") Coroutine { baseUrl: String ->
      withContext(Dispatchers.IO) {
        request(origin(context(), baseUrl), ApiNamespace.MOBILE_ADMIN, "/auth/captcha").publicResult()
      }
    }

    AsyncFunction("login") Coroutine {
        baseUrl: String, generation: String, username: String, password: String, captchaId: String, code: String ->
      withContext(Dispatchers.IO) {
        val credentials = JSONObject().put("username", username).put("password", password)
        login(context(), origin(context(), baseUrl), generation, "/auth/login", credentials,
          captchaId, code).publicResult()
      }
    }

    AsyncFunction("sendLoginEmailCode") Coroutine { baseUrl: String, email: String, captchaId: String, code: String ->
      withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email)
        request(origin(context(), baseUrl), ApiNamespace.MOBILE_ADMIN, "/auth/email-code", "POST", body,
          headers = captchaHeaders(captchaId, code)).publicResult(includeData = false)
      }
    }

    AsyncFunction("emailLogin") Coroutine {
        baseUrl: String, generation: String, email: String, emailCode: String, captchaId: String, code: String ->
      withContext(Dispatchers.IO) {
        val credentials = JSONObject().put("email", email).put("emailCode", emailCode)
        login(context(), origin(context(), baseUrl), generation, "/auth/email-login", credentials,
          captchaId, code).publicResult()
      }
    }

    AsyncFunction("beginBrowserAuthorization") Coroutine {
        baseUrl: String, generation: String, boundSources: List<String> ->
      withContext(Dispatchers.IO) {
        val context = context()
        val origin = origin(context, baseUrl)
        val identity = MobileCredentials.load(context, origin)
        if (identity.generation != generation || identity.session == null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        val url = BrowserAuthorization.begin(context, origin, identity, boundSources)
        ApiReply(200, "OK", JSONObject().put("url", url)
          .put("callbackUrl", BrowserAuthorization.callbackUrl(origin))).publicResult()
      }
    }

    AsyncFunction("finishBrowserAuthorization") Coroutine { baseUrl: String, url: String ->
      withContext(Dispatchers.IO) {
        val context = context()
        val origin = origin(context, baseUrl)
        val (pending, params) = BrowserAuthorization.take(context, origin, url)
          ?: return@withContext ApiReply(200, "OK").publicResult()
        val current = MobileCredentials.load(context, origin)
        val expected = pending.optString("userId")
        val session = current.session
        if (session == null || expected != session.userId || current.generation != pending.optString("generation")) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        if (params.getQueryParameter("cancel") == "1") {
          return@withContext ApiReply(200, "OK", JSONObject().put("result", "cancelled")).publicResult()
        }
        val source = params.getQueryParameters("source").singleOrNull()
        val baseline = pending.getJSONArray("boundSources")
        if (params.getQueryParameter("userId") != expected || source.isNullOrBlank() ||
          (0 until baseline.length()).any { baseline.getString(it) == source }) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        val reply = authenticatedRequest(context, origin, current.generation, ApiNamespace.ADMIN, "/me/oauth-bindings")
        if (reply.status != 200 || reply.code != "OK") return@withContext reply.publicResult(includeData = false)
        val bindings = reply.data as? org.json.JSONArray
        val bound = bindings != null && (0 until bindings.length()).any {
          bindings.getJSONObject(it).optString("source") == source
        }
        if (!bound) return@withContext ApiReply(404, "NOT_FOUND").publicResult()
        ApiReply(200, "OK", JSONObject().put("result", "bound").put("generation", current.generation)).publicResult()
      }
    }

    AsyncFunction("read") Coroutine { baseUrl: String, generation: String, resource: String ->
      withContext(Dispatchers.IO) {
        if (resource.matches(reviewQueueResource)) {
          return@withContext authenticated(baseUrl, generation, "/$resource", "GET", null,
            namespace = ApiNamespace.MOBILE_ADMIN)
        }
        val adminPath = when {
          resource == "me" -> "/me"
          resource == "capabilities" -> "/me/capabilities"
          resource == "menus" -> "/me/menus"
          resource.matches(reviewDetailResource) -> "/" + resource.removePrefix("review/")
          resource.matches(articleReadResource) -> "/$resource"
          else -> throw IllegalArgumentException("未知手机接口")
        }
        authenticated(baseUrl, generation, adminPath, "GET", null, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("readArticles") Coroutine {
      baseUrl: String, generation: String, page: Int, status: Int?, keyword: String, trash: Boolean ->
      withContext(Dispatchers.IO) {
        require(page in 1..100000 && (status == null || status in 0..2))
        val path = buildString {
          val trashFilter = if (trash) 1 else 0
          append("/articles?page=$page&pageSize=20&trash=$trashFilter")
          if (status != null) append("&status=$status")
          if (keyword.isNotBlank()) append("&keyword=${android.net.Uri.encode(keyword)}")
        }
        authenticated(baseUrl, generation, path, "GET", null, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("saveArticle") Coroutine {
      baseUrl: String, generation: String, id: String?, revision: String?, json: String ->
      withContext(Dispatchers.IO) {
        val body = JSONObject(json)
        if (id == null) {
          require(revision == null)
          authenticated(baseUrl, generation, "/articles", "POST", body, namespace = ApiNamespace.ADMIN)
        } else {
          require(id.matches(Regex("[1-9][0-9]{0,18}")) && !revision.isNullOrBlank())
          authenticated(baseUrl, generation, "/articles/$id", "PUT", body, mapOf("If-Revision" to revision),
            namespace = ApiNamespace.ADMIN)
        }
      }
    }

    AsyncFunction("submitReview") Coroutine {
      baseUrl: String, generation: String, queue: String, id: String, revision: String, status: Int ->
      withContext(Dispatchers.IO) {
        require(queue == "comments" || queue == "messages")
        val item = JSONObject().put("id", id).put("revision", revision)
        val body = JSONObject().put("items", org.json.JSONArray().put(item)).put("status", status)
        authenticated(baseUrl, generation, "/$queue/batch-review", "PUT", body, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("publishArticle") Coroutine {
      baseUrl: String, generation: String, id: String, revision: String ->
      withContext(Dispatchers.IO) {
        require(id.matches(articleIdPattern) && revision.isNotBlank())
        val item = JSONObject().put("id", id).put("revision", revision)
        val body = JSONObject().put("items", org.json.JSONArray().put(item)).put("status", 1)
        authenticated(baseUrl, generation, "/articles/batch-status", "PUT", body, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("pickArticleImage") Coroutine { generation: String ->
      val current = withContext(Dispatchers.IO) { MobileCredentials.load(context()).generation }
      if (current != generation) return@Coroutine null
      withContext(Dispatchers.Main) { articleImagePicker.launch("image/*")?.toString() }
    }

    AsyncFunction("uploadArticleImage") Coroutine {
      baseUrl: String, generation: String, source: String, cover: Boolean, uploadId: String ->
      withContext(Dispatchers.IO) {
        val resolver = context().contentResolver
        val uri = Uri.parse(source)
        if (uri.scheme != "content") return@withContext ApiReply(400, "INVALID_ARTICLE_IMAGE").publicResult()
        val mime = resolver.getType(uri)
        val extension = articleImageExtensions[mime]
          ?: return@withContext ApiReply(400, "INVALID_ARTICLE_IMAGE").publicResult()
        val bytes = try {
          resolver.openInputStream(uri)?.use { it.readArticleImage() }
        } catch (_: IOException) {
          null
        } catch (_: SecurityException) {
          null
        }
        if (bytes == null) return@withContext ApiReply(400, "INVALID_ARTICLE_IMAGE").publicResult()

        val boundary = UUID.randomUUID().toString()
        val usage = if (cover) "ARTICLE_COVER" else "ARTICLE_IMAGE"
        val prefix = "--$boundary\r\nContent-Disposition: form-data; name=\"usage\"\r\n\r\n$usage\r\n" +
          "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image.$extension\"\r\n" +
          "Content-Type: $mime\r\n\r\n"
        val multipart = prefix.toByteArray() + bytes + "\r\n--$boundary--\r\n".toByteArray()
        authenticated(baseUrl, generation, "/files", "POST", null,
          mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"), multipart = multipart,
          namespace = ApiNamespace.ADMIN, onUploadProgress = { emitUploadProgress(uploadId, it) })
      }
    }

    AsyncFunction("replyToMessage") Coroutine {
      baseUrl: String, generation: String, id: String, content: String ->
      withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,18}")))
        val body = JSONObject().put("content", content).put("contentFormat", 0).put("notifyReply", 0)
        authenticated(baseUrl, generation, "/messages/$id/replies", "POST", body, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("adminRequest") Coroutine {
      baseUrl: String, generation: String, method: String, path: String, bodyJson: String?, revision: String? ->
      withContext(Dispatchers.IO) {
        require(isAllowedAdminRequest(method, path)) { "不支持的后台接口请求" }
        val body = bodyJson?.takeIf { it.isNotBlank() }?.let(::JSONObject)
        val headers = if (!revision.isNullOrBlank()) mapOf("If-Revision" to revision) else emptyMap()
        authenticated(baseUrl, generation, path, method, body, headers, namespace = ApiNamespace.ADMIN)
      }
    }

    AsyncFunction("pickAdminFile") Coroutine { generation: String, kind: String ->
      val current = withContext(Dispatchers.IO) { MobileCredentials.load(context()).generation }
      if (current != generation) return@Coroutine null
      val mimes = when (kind) {
        "image" -> arrayOf("image/png", "image/jpeg", "image/webp")
        "audio" -> audioExtensionsByMime.keys.toTypedArray() + "audio/*"
        "lyric" -> arrayOf("text/plain", "application/json", "*/*")
        else -> arrayOf("*/*")
      }
      val uri = withContext(Dispatchers.Main) { adminFilePicker.launch(mimes) } ?: return@Coroutine null
      withContext(Dispatchers.IO) {
        val resolver = context().contentResolver
        var displayName: String? = null
        var sizeBytes: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
          if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
          }
        }
        val mime = resolver.getType(uri)
        JSONObject()
          .put("uri", uri.toString())
          .put("name", displayName ?: uri.lastPathSegment ?: "file")
          .put("mimeType", mime ?: JSONObject.NULL)
          .put("sizeBytes", sizeBytes?.toString() ?: JSONObject.NULL)
          .toString()
      }
    }

    AsyncFunction("uploadAdminFile") Coroutine {
      baseUrl: String, generation: String, source: String, endpoint: String, usage: String?, uploadId: String ->
      withContext(Dispatchers.IO) {
        val targetPath = when (endpoint) {
          "file" -> "/files"
          "display-image" -> "/files/display-images"
          else -> throw IllegalArgumentException("不支持的上传入口")
        }
        val context = context()
        val origin = origin(context, baseUrl)
        val state = MobileCredentials.load(context, origin)
        val session = state.session
        if (state.generation != generation || session == null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }

        val resolver = context.contentResolver
        val uri = Uri.parse(source)
        if (uri.scheme != "content") {
          return@withContext ApiReply(400, "VALIDATION_ERROR").publicResult()
        }
        var displayName: String? = null
        var sizeBytes: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
          if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && !cursor.isNull(idx)) displayName = cursor.getString(idx)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) sizeBytes = cursor.getLong(sizeIndex)
          }
        }
        val rawMime = resolver.getType(uri)?.lowercase(Locale.ROOT)
        val resolved = resolveUploadDescriptor(displayName, rawMime, endpoint == "display-image")
          ?: return@withContext ApiReply(400, "VALIDATION_ERROR").publicResult()

        val reply = streamUpload(
          origin = origin,
          path = targetPath,
          credential = session,
          fileName = resolved.fileName,
          mimeType = resolved.mimeType,
          usage = usage?.takeIf { it.isNotBlank() },
          maxBytes = resolved.maxBytes,
          sizeBytes = sizeBytes,
          onUploadProgress = { emitUploadProgress(uploadId, it) },
          openStream = {
            try {
              resolver.openInputStream(uri)
            } catch (_: IOException) {
              null
            } catch (_: SecurityException) {
              null
            }
          }
        )
        if (MobileCredentials.load(context).generation != generation) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        if (reply.status == 401 && reply.code == "UNAUTHENTICATED") {
          MobileCredentials.replace(context, generation, null)
        }
        reply.publicResult()
      }
    }

    AsyncFunction("downloadAdminFile") Coroutine { baseUrl: String, generation: String, fileId: String ->
      withContext(Dispatchers.IO) {
        require(fileId.matches(articleIdPattern)) { "文件 ID 无效" }
        val context = context()
        val origin = origin(context, baseUrl)
        val state = MobileCredentials.load(context, origin)
        val session = state.session
        if (state.generation != generation || session == null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }

        val targetDir = File(context.cacheDir, "admin-files/$generation")
        val reply = streamFileToCache(
          origin = origin,
          path = "/files/$fileId/content",
          credential = session,
          targetDir = targetDir,
          fileId = fileId
        )
        if (MobileCredentials.load(context).generation != generation) {
          targetDir.deleteRecursively()
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        if (reply.status == 401 && reply.code == "UNAUTHENTICATED") {
          MobileCredentials.replace(context, generation, null)
        }
        reply.publicResult()
      }
    }

    AsyncFunction("playAdminFileAudio") { fileId: String, generation: String, requestId: String, promise: Promise ->
      playPreview(generation, requestId, promise) { context, session ->
        require(origin(context, session.origin) == session.origin)
        session.audioSource(fileId)
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("playAudio") { source: String, generation: String, requestId: String, promise: Promise ->
      playPreview(generation, requestId, promise) { context, _ ->
        val uri = Uri.parse(source)
        val allowed = when (uri.scheme?.lowercase(Locale.ROOT)) {
          "file" -> {
            val file = uri.path?.let(::File)?.canonicalFile
            val cacheRoot = File(context.cacheDir, "admin-files/$generation").canonicalFile
            file != null && file.isFile && file.path.startsWith(cacheRoot.path + File.separator)
          }
          "http", "https" -> !uri.host.isNullOrBlank()
          else -> false
        }
        require(allowed)
        uri to emptyMap()
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("saveImageToGallery") Coroutine { imageUrl: String, filename: String?, generation: String? ->
      withContext(Dispatchers.IO) {
        saveImageToSystemGallery(context(), imageUrl, filename, generation)
      }
    }

    AsyncFunction("stopAudio") {
      preview?.finish()
      JSONObject().put("playing", false).toString()
    }.runOnQueue(Queues.MAIN)

    Function("audioState") {
      val source = activeAudioSource
      JSONObject().put("playing", source != null).put("source", source ?: JSONObject.NULL).toString()
    }

    AsyncFunction("summaryState") Coroutine { generation: String ->
      withContext(Dispatchers.IO) {
        MobileSummary.state(context(), generation).toString()
      }
    }

    AsyncFunction("refreshSummary") Coroutine { generation: String ->
      withContext(Dispatchers.IO) {
        val context = context()
        MobileSummary.refresh(context, generation)
        MobileSummary.state(context, generation).toString()
      }
    }

    AsyncFunction("setWidgetNumbers") Coroutine { generation: String, show: Boolean ->
      withContext(Dispatchers.IO) {
        MobileSummary.setWidgetNumbers(context(), generation, show)
      }
    }

    AsyncFunction("setReviewReminder") Coroutine { generation: String, queue: String, enabled: Boolean ->
      withContext(Dispatchers.IO) {
        ReviewReminders.setEnabled(context(), generation, queue, enabled)
        MobileSummary.state(context(), generation).toString()
      }
    }

    AsyncFunction("logout") Coroutine { baseUrl: String, generation: String ->
      withContext(Dispatchers.IO) {
        withContext(Dispatchers.Main) { preview?.finish() }
        val context = context()
        File(context.cacheDir, "admin-files").deleteRecursively()
        val origin = origin(context, baseUrl)
        val current = MobileCredentials.load(context, origin)
        if (current.generation != generation ||
          MobileCredentials.replace(context, generation, null) == null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        val session = current.session ?: return@withContext ApiReply(200, "OK").publicResult()
        request(origin, ApiNamespace.MOBILE_ADMIN, "/auth/logout", "POST", credential = session)
          .publicResult(includeData = false)
      }
    }
  }

  /** 两种登录均由原生端保存令牌，JS 只读取账号和代次。 */
  private fun login(context: Context, origin: String, generation: String, path: String,
    credentials: JSONObject, captchaId: String, code: String): ApiReply {
    // 1. 核对当前代次且未登录，防止覆盖已有会话。
    val state = MobileCredentials.load(context, origin)
    if (state.generation != generation || state.session != null) {
      return ApiReply(409, "SESSION_ACCOUNT_CHANGED")
    }

    // 2. 调用手机登录接口并校验返回的令牌与用户 ID。
    val reply = request(origin, ApiNamespace.MOBILE_ADMIN, path, "POST", credentials,
      headers = captchaHeaders(captchaId, code))
    if (reply.status != 200 || reply.code != "OK") {
      return reply.copy(data = null)
    }
    val payload = reply.data as? JSONObject
    val token = payload?.optString("token").orEmpty()
    val userId = payload?.optJSONObject("user")?.optString("userId").orEmpty()
    if (token.isBlank() || !userId.matches(Regex("[1-9][0-9]*"))) {
      return ApiReply(502, "INVALID_RESPONSE")
    }

    // 3. 写入本地加密凭据；若期间代次已变则立即登出刚签发的令牌。
    val session = Credential(origin, userId, token)
    val next = MobileCredentials.replace(context, generation, session)
    if (next == null) {
      request(origin, ApiNamespace.MOBILE_ADMIN, "/auth/logout", "POST", credential = session)
      return ApiReply(409, "SESSION_ACCOUNT_CHANGED")
    }
    return ApiReply(200, "OK", JSONObject().put("generation", next.generation).put("userId", userId))
  }

  private fun captchaHeaders(captchaId: String, code: String) = mapOf(
    "X-Captcha-Id" to captchaId,
    "X-Captcha-Code" to code
  )

  /** 停止并释放当前音频播放器实例。 */
  /** 在主线程按调用顺序替换试听，网络缓冲交给播放器异步处理。 */
  private fun playPreview(
    generation: String, requestId: String, promise: Promise,
    source: (Context, Credential) -> Pair<Uri, Map<String, String>>
  ) {
    val context = context()
    val state = MobileCredentials.load(context)
    val session = state.session
    if (destroyed || state.generation != generation || session == null) {
      promise.resolve(audioFailure("SESSION_ACCOUNT_CHANGED"))
      return
    }
    preview?.finish()
    try {
      val (uri, headers) = source(context, session)
      val next = AudioPreview(requestId, promise)
      preview = next
      synchronized(MobileCredentials) {
        if (MobileCredentials.load(context).generation != generation) {
          next.finish("SESSION_ACCOUNT_CHANGED")
          return
        }
        MobileCredentials.cancelAudio = next.cancel
      }
      next.prepare(context, generation, uri, headers)
    } catch (_: Exception) {
      val current = preview
      if (current == null) {
        promise.resolve(audioFailure("INVALID_AUDIO_SOURCE"))
      } else {
        current.finish("AUDIO_PLAY_FAILED")
      }
    }
  }

  private fun audioFailure(error: String) = JSONObject().put("playing", false).put("error", error).toString()

  /** 每次试听单独持有播放器和超时任务，旧回调只能结束自己的试听。 */
  private inner class AudioPreview(private val requestId: String, private val promise: Promise) {
    private val player = MediaPlayer()
    private var started = false
    private val timeout = Runnable { finish("AUDIO_TIMEOUT") }
    val cancel: () -> Unit = {
      audioHandler.post { finish("SESSION_ACCOUNT_CHANGED") }
    }

    fun prepare(context: Context, generation: String, uri: Uri, headers: Map<String, String>) {
      player.setAudioAttributes(
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
          .build()
      )
      player.setOnPreparedListener {
        if (preview !== this) return@setOnPreparedListener
        audioHandler.removeCallbacks(timeout)
        try {
          // 换号与开始播放互斥，避免旧音频在清理消息到达前响起。
          synchronized(MobileCredentials) {
            if (destroyed || MobileCredentials.load(context).generation != generation) {
              finish("SESSION_ACCOUNT_CHANGED")
              return@setOnPreparedListener
            }
            player.start()
          }
          started = true
          activeAudioSource = uri.toString()
          promise.resolve(JSONObject().put("playing", true).toString())
        } catch (_: Exception) {
          finish("AUDIO_PLAY_FAILED")
        }
      }
      player.setOnErrorListener { _, _, _ ->
        finish("AUDIO_PLAY_FAILED")
        true
      }
      player.setOnCompletionListener { finish() }
      player.setOnInfoListener { _, what, _ ->
        if (preview === this && started) {
          when (what) {
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> audioHandler.postDelayed(timeout, 30_000L)
            MediaPlayer.MEDIA_INFO_BUFFERING_END -> audioHandler.removeCallbacks(timeout)
          }
        }
        false
      }
      player.setDataSource(context, uri, headers)
      audioHandler.postDelayed(timeout, 30_000L)
      player.prepareAsync()
    }

    fun finish(error: String? = null) {
      if (preview !== this) return
      preview = null
      activeAudioSource = null
      audioHandler.removeCallbacks(timeout)
      synchronized(MobileCredentials) {
        if (MobileCredentials.cancelAudio === cancel) MobileCredentials.cancelAudio = null
      }
      player.release()
      if (!started) {
        promise.resolve(audioFailure(error ?: "AUDIO_CANCELLED"))
      } else if (!destroyed) {
        sendEvent("onAudioEnded", mapOf("requestId" to requestId, "error" to error))
      }
    }
  }

  private fun context(): Context = checkNotNull(appContext.reactContext).applicationContext

  private fun authenticated(
    baseUrl: String, generation: String, path: String, method: String, body: JSONObject?,
    headers: Map<String, String> = emptyMap(), multipart: ByteArray? = null,
    namespace: ApiNamespace,
    onUploadProgress: ((Int) -> Unit)? = null
  ): String = authenticatedRequest(
    context(), baseUrl, generation, namespace, path, method, body, headers, multipart,
    onUploadProgress = onUploadProgress
  ).publicResult()

  /** 将上传进度发给对应请求的界面。 */
  private fun emitUploadProgress(uploadId: String, percentage: Int) {
    sendEvent("onUploadProgress", mapOf("uploadId" to uploadId, "percentage" to percentage))
  }
}

/** 封装待上传文件的规范名称、MIME 类型和大小上限。 */
private data class UploadDescriptor(val fileName: String, val mimeType: String, val maxBytes: Long)

/** 根据文件名与 MIME 类型推断受支持的上传文件描述，不合法时返回 null。 */
private fun resolveUploadDescriptor(displayName: String?, rawMime: String?, imageOnly: Boolean): UploadDescriptor? {
  val cleanedName = (displayName ?: "").replace(Regex("[/\\\\\\p{Cc}]"), "").trim()
  val extFromName = cleanedName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    .takeIf { cleanedName.contains('.') && it.isNotEmpty() }
  val extFromMime = when (rawMime) {
    "image/png" -> "png"
    "image/jpeg", "image/jpg" -> "jpg"
    "image/webp" -> "webp"
    "text/plain" -> "lrc"
    "application/json" -> "json"
    else -> audioExtensionsByMime[rawMime?.substringBefore(';')?.trim()]
  }
  val ext = when {
    extFromName != null && supportedUploadMime(extFromName) != null -> extFromName
    extFromMime != null -> extFromMime
    else -> return null
  }
  val mime = supportedUploadMime(ext) ?: return null
  if (imageOnly && !mime.startsWith("image/")) {
    return null
  }
  val maxBytes = when {
    mime.startsWith("image/") -> 10L * 1024 * 1024
    mime.startsWith("audio/") -> MAX_AUDIO_BYTES
    else -> 1024L * 1024
  }
  val finalName = if (cleanedName.isNotEmpty() && cleanedName.contains('.')) cleanedName else "upload.$ext"
  return UploadDescriptor(finalName, mime, maxBytes)
}

/** 根据扩展名返回允许上传的 MIME 类型。 */
private fun supportedUploadMime(ext: String): String? = when (ext) {
  "png" -> "image/png"
  "jpg", "jpeg" -> "image/jpeg"
  "webp" -> "image/webp"
  "mp3" -> "audio/mpeg"
  "wav" -> "audio/wav"
  "ogg", "opus" -> "audio/ogg"
  "m4a" -> "audio/mp4"
  "aac" -> "audio/aac"
  "flac" -> "audio/flac"
  "lrc", "txt" -> "text/plain"
  "json" -> "application/json"
  else -> null
}

/** 按当前站点及代次发请求，换号期间返回的数据直接丢弃。 */
internal fun authenticatedRequest(
  context: Context, baseUrl: String, generation: String, namespace: ApiNamespace, path: String, method: String = "GET",
  body: JSONObject? = null, headers: Map<String, String> = emptyMap(),
  multipart: ByteArray? = null, image: Boolean = false, onUploadProgress: ((Int) -> Unit)? = null
): ApiReply {
  val origin = origin(context, baseUrl)
  // 1. 发请求前核对站点和账号代次，取出当前凭据。
  val state = MobileCredentials.load(context, origin)
  val session = state.session
  if (state.generation != generation || session == null) {
    return ApiReply(409, "SESSION_ACCOUNT_CHANGED")
  }

  // 2. 请求结束后再核对代次，丢弃换号期间返回的结果。
  val reply = request(origin, namespace, path, method, body, session, headers, multipart, image, onUploadProgress)
  if (MobileCredentials.load(context).generation != generation) {
    return ApiReply(409, "SESSION_ACCOUNT_CHANGED")
  }
  // 3. 服务端明确确认会话失效时，清除本机凭据和此账号的摘要。
  if (reply.status == 401 && reply.code == "UNAUTHENTICATED") {
    MobileCredentials.replace(context, generation, null)
  }
  return reply
}

/** 校验并规范化后台站点来源，正式环境仅允许 HTTPS，调试构建允许回环 HTTP。 */
private fun origin(context: Context, baseUrl: String): String {
  val uri = URI(baseUrl)
  val debug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
  val loopback = debug && uri.scheme == "http" && uri.host == "127.0.0.1"
  require((uri.scheme == "https" || loopback) && uri.host != null &&
    uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
    uri.rawPath in listOf("", "/")) { "手机接口需要 HTTPS 站点地址" }
  return URI(uri.scheme, null, uri.host.lowercase(), uri.port, null, null, null).toASCIIString()
}

internal val articleIdPattern = Regex("[1-9][0-9]{0,18}")
private val reviewQueueResource = Regex("review/(comments|messages)\\?page=[1-9][0-9]{0,5}")
private val reviewDetailResource = Regex("review/(comments|messages)/[1-9][0-9]{0,18}(/conversation\\?page=[1-9][0-9]{0,5})?")
private val articleReadResource = Regex("articles/[1-9][0-9]{0,18}|(categories|tags)\\?page=[1-9][0-9]{0,5}&pageSize=100")
private val resourceDetailPath = Regex(
  "/(articles|categories|tags|comments|messages|links|files|music|rss-subscriptions|home/social-links|cv/experiences|cv/skills|visitors|users|roles|permissions|menus|operation-logs)/[1-9][0-9]{0,18}"
)
private val configDetailPath = Regex("/configs/(site|comment|message)")
private val discussionConversationPath = Regex("/(comments|messages)/[1-9][0-9]{0,18}/conversation")
private val sortOrderPath = Regex("/(categories|links|music|home/social-links|cv/experiences|cv/skills)/sort-order")
private val listGetPaths = setOf(
  "/articles", "/categories", "/tags", "/comments", "/messages", "/links", "/files", "/music", "/rss-subscriptions",
  "/configs", "/home/profile", "/home/social-links", "/cv/experiences", "/cv/skills",
  "/statistics/overview", "/statistics/page-views", "/statistics/visitors",
  "/statistics/provinces", "/statistics/articles", "/statistics/referers",
  "/visitors", "/page-views", "/users", "/roles", "/permissions", "/menus", "/operation-logs"
)
private val createOrBatchPostPaths = setOf(
  "/articles/batch-recycle", "/articles/batch-restore", "/articles/batch-permanent-delete",
  "/categories", "/categories/batch-delete",
  "/tags", "/tags/batch-delete",
  "/comments/batch-delete",
  "/messages/batch-delete",
  "/links", "/links/batch-delete",
  "/files/batch-delete",
  "/music", "/music/batch-delete",
  "/rss-subscriptions/batch-delete",
  "/home/social-links", "/home/social-links/batch-delete",
  "/cv/experiences", "/cv/experiences/batch-delete",
  "/cv/skills", "/cv/skills/batch-delete",
  "/visitors/batch-delete",
  "/page-views/batch-delete",
  "/users", "/users/batch-delete", "/roles", "/roles/batch-delete",
  "/permissions", "/permissions/batch-delete", "/menus", "/menus/batch-delete",
  "/operation-logs/batch-delete", "/me/email-change-code"
)
private val batchPutPaths = setOf(
  "/articles/batch-status",
  "/categories/batch-status",
  "/comments/batch-review",
  "/messages/batch-review",
  "/links/batch-status",
  "/music/batch-status",
  "/rss-subscriptions/batch-status",
  "/home/profile",
  "/home/social-links/batch-status",
  "/cv/experiences/batch-status",
  "/cv/skills/batch-status",
  "/visitors/batch-block",
  "/visitors/batch-unblock",
  "/users/batch-enable", "/users/batch-disable", "/roles/batch-status", "/permissions/batch-status",
  "/menus/batch-status", "/me/password"
)
private val updatePutDetailPath = Regex("/(categories|tags|links|music|home/social-links|cv/experiences|cv/skills|users|roles|permissions|menus)/[1-9][0-9]{0,18}")

private val userMobileSessionsPath = Regex("/users/[1-9][0-9]{0,18}/mobile-sessions")
private val revokeSessionsPath = Regex("/users/[1-9][0-9]{0,18}/(sessions|mobile-sessions/[a-f0-9]{64})")
private val emailChangeCodePath = Regex("/users/[1-9][0-9]{0,18}/email-change-code")
private val grantsPath = Regex("/users/[1-9][0-9]{0,18}/roles|/roles/[1-9][0-9]{0,18}/grants")
private val oauthBindingPath = Regex("/me/oauth-bindings/(GITHUB|GITEE|QQ)")
private val menuSortOrderPath = Regex("/menus/sort-order(\\?parentId=[1-9][0-9]{0,18})?")

/** 只放行当前已接入手机端的后台管理路由，避免任意路径转发。 */
private fun isAllowedAdminRequest(method: String, path: String): Boolean {
  if (!path.startsWith("/") || path.contains("..") || path.any { it.isWhitespace() || it.isISOControl() }) {
    return false
  }
  val routePath = path.substringBefore('?')
  return when (method) {
    "GET" -> routePath in listGetPaths || path == "/operation-logs/types" ||
      routePath.matches(discussionConversationPath) ||
      path.matches(menuSortOrderPath) ||
      (routePath == path && (routePath.matches(userMobileSessionsPath) || routePath == "/me/oauth-bindings")) ||
      (routePath == path && (
        routePath.matches(resourceDetailPath) ||
          routePath.matches(configDetailPath) ||
          routePath.matches(sortOrderPath)
        ))
    "POST" -> routePath == path && (routePath in createOrBatchPostPaths || routePath.matches(emailChangeCodePath))
    "PUT" -> path.matches(menuSortOrderPath) || (routePath == path && (
      routePath.matches(updatePutDetailPath) || routePath.matches(grantsPath) ||
        routePath.matches(configDetailPath) ||
        routePath in batchPutPaths ||
        routePath.matches(sortOrderPath)
      ))
    "PATCH" -> path == "/me/profile"
    "DELETE" -> path == "/me/password" || path.matches(revokeSessionsPath) || path.matches(oauthBindingPath)
    else -> false
  }
}

/** 下载公开图片并写入系统相册（Pictures/DriftingLeaves），供头像大图预览保存。 */
/** 保存公开图片、已选图片或当前会话下载的封面。 */
private fun saveImageToSystemGallery(
  context: Context,
  imageUrl: String,
  preferredName: String?,
  generation: String?
): String {
  fun failure(message: String) = JSONObject().put("saved", false).put("message", message).toString()
  val trimmed = imageUrl.trim()
  val parsed = try {
    URI(trimmed)
  } catch (_: Exception) {
    return failure("图片地址无效")
  }
  val scheme = parsed.scheme?.lowercase(Locale.ROOT)
  val local = scheme == "content" || scheme == "file"
  val maxBytes = 20 * 1024 * 1024
  val bytes: ByteArray
  val contentType: String
  try {
    fun InputStream.readImage(): ByteArray? {
      val buffer = java.io.ByteArrayOutputStream()
      val chunk = ByteArray(8192)
      while (true) {
        val read = read(chunk)
        if (read < 0) break
        if (buffer.size() + read > maxBytes) return null
        buffer.write(chunk, 0, read)
      }
      return buffer.toByteArray()
    }
    if (local) {
      if (generation == null || MobileCredentials.load(context).generation != generation) {
        return failure("会话已切换")
      }
      val uri = Uri.parse(trimmed)
      if (scheme == "file") {
        val cache = File(context.cacheDir, "admin-files/$generation").canonicalFile
        val file = File(parsed).canonicalFile
        if (file.parentFile != cache || !file.isFile) return failure("图片已失效")
        contentType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension).orEmpty()
        bytes = file.inputStream().use { it.readImage() } ?: return failure("图片超过 20 MiB 限制")
      } else {
        val resolver = context.contentResolver
        contentType = resolver.getType(uri).orEmpty()
        if (contentType !in articleImageExtensions) return failure("图片格式不支持")
        val input = resolver.openInputStream(uri) ?: return failure("图片已失效")
        bytes = input.use { it.readImage() } ?: return failure("图片超过 20 MiB 限制")
      }
      if (MobileCredentials.load(context).generation != generation) return failure("会话已切换")
    } else {
      if ((scheme != "http" && scheme != "https") || parsed.host.isNullOrBlank()) {
        return failure("图片地址无效")
      }
      val connection = (URL(trimmed).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        instanceFollowRedirects = true
        requestMethod = "GET"
      }
      try {
        val status = connection.responseCode
        if (status !in 200..299) return failure("下载图片失败（HTTP $status）")
        contentType = connection.contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        bytes = connection.inputStream.use { it.readImage() } ?: return failure("图片超过 20 MiB 限制")
      } finally {
        connection.disconnect()
      }
    }
  } catch (_: Exception) {
    return failure(if (local) "读取图片失败" else "下载图片失败，请检查网络")
  }
  if (bytes.isEmpty()) return failure("图片内容为空")

  val mime = when {
    contentType.startsWith("image/") -> contentType
    bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
    bytes.size >= 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() -> "image/jpeg"
    else -> return failure("图片格式不支持")
  }
  val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: return failure("图片格式不支持")
  val baseName = preferredName?.trim()?.replace(Regex("[^a-zA-Z0-9_-]"), "")?.take(40).orEmpty()
    .ifEmpty { "image_${System.currentTimeMillis()}" }
  val displayName = "$baseName.$ext"

  return try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DriftingLeaves")
        put(MediaStore.Images.Media.IS_PENDING, 1)
      }
      val resolver = context.contentResolver
      val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return JSONObject().put("saved", false).put("message", "无法写入系统相册").toString()
      try {
        resolver.openOutputStream(uri)?.use { out ->
          out.write(bytes)
          out.flush()
        } ?: throw IOException("openOutputStream returned null")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
      } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
      }
    } else {
      @Suppress("DEPRECATION")
      val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "DriftingLeaves")
      if (!dir.exists()) dir.mkdirs()
      val target = File(dir, displayName)
      target.writeBytes(bytes)
      MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
    }
    JSONObject().put("saved", true).toString()
  } catch (_: Exception) {
    JSONObject().put("saved", false).put("message", "保存到相册失败").toString()
  }
}
