package xyz.driftingleaves.admin.buildinfo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.UUID

class MobileSessionModule : Module() {
  private lateinit var articleImagePicker: AppContextActivityResultLauncher<String, Uri?>

  override fun definition() = ModuleDefinition {
    Name("MobileSession")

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
    }

    Function("takeColdWidgetTarget") {
      ReviewWidgetEntryActivity.takeColdTarget()
    }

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
        request(origin(context(), baseUrl), "/auth/captcha").publicResult()
      }
    }

    AsyncFunction("login") Coroutine {
        baseUrl: String, generation: String, username: String, password: String, captchaId: String, code: String ->
      withContext(Dispatchers.IO) {
        val context = context()
        val origin = origin(context, baseUrl)
        val state = MobileCredentials.load(context, origin)
        if (state.generation != generation || state.session != null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }

        val credentials = JSONObject().put("username", username).put("password", password)
        val reply = request(origin, "/auth/login", "POST", credentials, headers = mapOf(
          "X-Captcha-Id" to captchaId,
          "X-Captcha-Code" to code
        ))
        if (reply.status != 200 || reply.code != "OK") {
          return@withContext reply.publicResult(includeData = false)
        }

        val payload = reply.data as? JSONObject
        val token = payload?.optString("token").orEmpty()
        val userId = payload?.optJSONObject("user")?.optString("userId").orEmpty()
        if (token.isBlank() || !userId.matches(Regex("[1-9][0-9]*"))) {
          return@withContext ApiReply(502, "INVALID_RESPONSE").publicResult()
        }
        val next = MobileCredentials.replace(context, state.generation, Credential(origin, userId, token))
          ?: return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        ApiReply(200, "OK", JSONObject().put("generation", next.generation).put("userId", userId)).publicResult()
      }
    }

    AsyncFunction("read") Coroutine { baseUrl: String, generation: String, resource: String ->
      withContext(Dispatchers.IO) {
        val path = when (resource) {
          "me" -> "/me"
          "capabilities" -> "/me/capabilities"
          "menus" -> "/me/menus"
          else -> {
            require(resource.matches(Regex("review/(comments|messages)(\\?page=[1-9][0-9]{0,5}|/[1-9][0-9]{0,18}(/conversation\\?page=[1-9][0-9]{0,5})?)")) ||
              resource.matches(Regex("articles/[1-9][0-9]{0,18}|(categories|tags)\\?page=[1-9][0-9]{0,5}&pageSize=100"))) {
              "未知手机接口"
            }
            "/$resource"
          }
        }
        authenticated(baseUrl, generation, path, "GET", null)
      }
    }

    AsyncFunction("readArticles") Coroutine {
      baseUrl: String, generation: String, page: Int, status: Int?, keyword: String ->
      withContext(Dispatchers.IO) {
        require(page in 1..100000 && (status == null || status in 0..2))
        val path = buildString {
          append("/articles?page=$page&pageSize=20")
          if (status != null) append("&status=$status")
          if (keyword.isNotBlank()) append("&keyword=${android.net.Uri.encode(keyword)}")
        }
        authenticated(baseUrl, generation, path, "GET", null)
      }
    }

    AsyncFunction("saveArticle") Coroutine {
      baseUrl: String, generation: String, id: String?, revision: String?, json: String ->
      withContext(Dispatchers.IO) {
        val body = JSONObject(json)
        if (id == null) {
          require(revision == null)
          authenticated(baseUrl, generation, "/articles", "POST", body)
        } else {
          require(id.matches(Regex("[1-9][0-9]{0,18}")) && !revision.isNullOrBlank())
          authenticated(baseUrl, generation, "/articles/$id", "PUT", body, mapOf("If-Revision" to revision))
        }
      }
    }

    AsyncFunction("submitReview") Coroutine {
      baseUrl: String, generation: String, queue: String, id: String, revision: String, status: Int ->
      withContext(Dispatchers.IO) {
        require(queue == "comments" || queue == "messages")
        val item = JSONObject().put("id", id).put("revision", revision)
        val body = JSONObject().put("items", org.json.JSONArray().put(item)).put("status", status)
        authenticated(baseUrl, generation, "/review/$queue/batch-review", "PUT", body)
      }
    }

    AsyncFunction("publishArticle") Coroutine {
      baseUrl: String, generation: String, id: String, revision: String ->
      withContext(Dispatchers.IO) {
        require(id.matches(articleIdPattern) && revision.isNotBlank())
        val item = JSONObject().put("id", id).put("revision", revision)
        val body = JSONObject().put("items", org.json.JSONArray().put(item)).put("status", 1)
        authenticated(baseUrl, generation, "/articles/batch-status", "PUT", body)
      }
    }

    AsyncFunction("pickArticleImage") Coroutine { generation: String ->
      val current = withContext(Dispatchers.IO) { MobileCredentials.load(context()).generation }
      if (current != generation) return@Coroutine null
      withContext(Dispatchers.Main) { articleImagePicker.launch("image/*")?.toString() }
    }

    AsyncFunction("uploadArticleImage") Coroutine {
      baseUrl: String, generation: String, source: String, cover: Boolean ->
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
        authenticated(baseUrl, generation, "/article-images", "POST", null,
          mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"), multipart = multipart)
      }
    }

    AsyncFunction("readArticleImage") Coroutine { baseUrl: String, generation: String, id: String, fileId: String ->
      withContext(Dispatchers.IO) {
        require(id.matches(articleIdPattern) && fileId.matches(articleIdPattern))
        authenticated(baseUrl, generation, "/articles/$id/files/$fileId/content", "GET", null, image = true)
      }
    }

    AsyncFunction("replyToMessage") Coroutine {
      baseUrl: String, generation: String, id: String, content: String ->
      withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,18}")))
        val body = JSONObject().put("content", content).put("contentFormat", 0).put("notifyReply", 0)
        authenticated(baseUrl, generation, "/review/messages/$id/replies", "POST", body)
      }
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
        val context = context()
        val origin = origin(context, baseUrl)
        val current = MobileCredentials.load(context, origin)
        if (current.generation != generation ||
          MobileCredentials.replace(context, generation, null) == null) {
          return@withContext ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
        }
        val session = current.session ?: return@withContext ApiReply(200, "OK").publicResult()
        request(origin, "/auth/logout", "POST", credential = session).publicResult(includeData = false)
      }
    }
  }

  private fun context(): Context = checkNotNull(appContext.reactContext).applicationContext

  private fun authenticated(
    baseUrl: String, generation: String, path: String, method: String, body: JSONObject?,
    headers: Map<String, String> = emptyMap(), multipart: ByteArray? = null, image: Boolean = false
  ): String {
    val context = context()
    val origin = origin(context, baseUrl)
    // 1. 发请求前核对站点和账号代次，取出当前凭据。
    val state = MobileCredentials.load(context, origin)
    val session = state.session
    if (state.generation != generation || session == null) {
      return ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
    }

    // 2. 请求结束后再核对代次，丢弃换号期间返回的结果。
    val reply = request(origin, path, method, body, session, headers, multipart, image)
    if (MobileCredentials.load(context).generation != generation) {
      return ApiReply(409, "SESSION_ACCOUNT_CHANGED").publicResult()
    }
    // 3. 服务端明确确认会话失效时，清除本机凭据和此账号的摘要。
    if (reply.status == 401 && reply.code == "UNAUTHENTICATED") {
      MobileCredentials.replace(context, generation, null)
    }
    return reply.publicResult()
  }

  private fun origin(context: Context, baseUrl: String): String {
    val uri = URI(baseUrl)
    val debug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val loopback = debug && uri.scheme == "http" && uri.host == "127.0.0.1"
    require((uri.scheme == "https" || loopback) && uri.host != null &&
      uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
      uri.rawPath in listOf("", "/")) { "手机接口需要 HTTPS 站点地址" }
    return URI(uri.scheme, null, uri.host.lowercase(), uri.port, null, null, null).toASCIIString()
  }

}

private val articleIdPattern = Regex("[1-9][0-9]{0,18}")
