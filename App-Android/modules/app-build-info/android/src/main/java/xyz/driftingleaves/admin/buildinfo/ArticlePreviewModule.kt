package xyz.driftingleaves.admin.buildinfo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.view.MotionEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.viewevent.EventDispatcher
import expo.modules.kotlin.views.ExpoView
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID

/**
 * 文章预览模块
 * 注册本地预览视图，并向编辑器提供正文、选区和输入法组合状态。
 */
class ArticlePreviewModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("ArticlePreview")

    // 改写前读取 Android 输入框，避免在输入法还在组合文字时替换正文。
    AsyncFunction("bodySelection") { tag: Int ->
      val input = appContext.findView<EditText>(tag) ?: return@AsyncFunction null
      val text = input.editableText
      mapOf(
        "body" to text.toString(),
        "start" to Selection.getSelectionStart(text),
        "end" to Selection.getSelectionEnd(text),
        "composing" to (BaseInputConnection.getComposingSpanStart(text) >= 0)
      )
    }.runOnQueue(Queues.MAIN)

    View(ArticlePreviewView::class) {
      Events("onSessionError")
      Prop("snapshot") { view: ArticlePreviewView, snapshot: String -> view.setSnapshot(snapshot) }
      OnViewDestroys { view: ArticlePreviewView -> view.dispose() }
    }
  }
}

private const val previewHost = "appassets.androidplatform.net"
private const val previewUrl = "https://$previewHost/index.html"
private const val darkPreviewUrl = "$previewUrl?dark=1"
private val previewAssets = mapOf("/index.html" to "text/html", "/preview.js" to "text/javascript", "/preview.css" to "text/css")
private val imagePath = Regex("/image/([0-9a-f-]{36})/([1-9][0-9]{0,18})")

/**
 * 文章预览快照
 * 让正文版本和本机图片映射保持一致，避免混用不同版本的插图。
 */
private class PreviewSnapshot(val content: JSONObject) {
  val version: String = UUID.randomUUID().toString()
  val articleId: String = content.optString("articleId")
  val site: String = content.getString("site")
  val generation: String = content.getString("generation")
  val localImages: JSONObject? = content.optJSONObject("localImages")
}

/**
 * 本地文章预览视图
 * 在 WebView 中加载随包资源，按当前快照处理正文图片请求。
 */
internal class ArticlePreviewView(context: Context, appContext: AppContext) : ExpoView(context, appContext) {
  override val shouldUseAndroidLayout = true
  private val onSessionError by EventDispatcher()
  private val web = WebView(context).apply { setBackgroundColor(Color.TRANSPARENT) }
  @Volatile private var snapshot: PreviewSnapshot? = null
  private var previous = ""
  private var ready = false

  init {
    addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    web.settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      allowFileAccess = false
      allowContentAccess = false
      blockNetworkLoads = true
      setSupportMultipleWindows(false)
    }
    if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
      WebView.setWebContentsDebuggingEnabled(true)
    }
    web.addJavascriptInterface(ArticleClipboard(context), "ArticleClipboard")
    web.webViewClient = object : WebViewClient() {
      override fun onPageFinished(view: WebView, url: String) {
        if (url != previewUrl && url != darkPreviewUrl) return
        ready = true
        render()
      }

      override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (request.isForMainFrame && request.hasGesture() && url.host != previewHost
          && url.scheme in listOf("http", "https", "mailto")) {
          try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
          } catch (_: ActivityNotFoundException) {
            // 没有处理该链接的应用时保留预览。
          }
        }
        return true
      }

      override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val url = request.url
        if (url.scheme != "https" || url.encodedAuthority != previewHost || request.method != "GET") return missing()
        val path = url.encodedPath ?: return missing()
        val mime = previewAssets[path]
        if (mime != null && request.isForMainFrame == (path == "/index.html")) {
          if (path == "/index.html" && url.encodedQuery == "dark=1") {
            val html = context.assets.open("article-preview$path").bufferedReader().use { it.readText() }
              .replace("<html lang=", "<html class=\"dark\" lang=")
              .replace("<meta charset=\"utf-8\">", "<meta charset=\"utf-8\"><meta name=\"color-scheme\" content=\"dark\">")
            return WebResourceResponse(mime, "UTF-8", ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
          }
          return WebResourceResponse(mime, "UTF-8", context.assets.open("article-preview$path"))
        }
        if (request.isForMainFrame) return missing()
        val match = imagePath.matchEntire(path) ?: return missing()
        val current = snapshot ?: return missing()
        if (match.groupValues[1] != current.version) return missing()
        return loadImage(current, match.groupValues[2])
      }
    }
    // 触摸正文时由 WebView 滚动，抽屉仍可从预览区域外滚动。
    web.setOnTouchListener { view, event ->
      if (event.actionMasked == MotionEvent.ACTION_DOWN) {
        view.parent.requestDisallowInterceptTouchEvent(true)
      }
      false
    }
  }

  /** 更新预览快照并在页面就绪后重新渲染。 */
  fun setSnapshot(data: String) {
    if (data == previous) return
    val firstSnapshot = snapshot == null
    val current = PreviewSnapshot(JSONObject(data))
    previous = data
    snapshot = current
    val dark = current.content.getBoolean("dark")
    web.setBackgroundColor(if (dark) Color.rgb(35, 35, 35) else Color.WHITE)
    if (firstSnapshot) {
      web.loadUrl(if (dark) darkPreviewUrl else previewUrl)
    } else if (ready) {
      render()
    }
  }

  /** 向页面脚本注入最新预览数据。 */
  private fun render() {
    val current = snapshot ?: return
    // 图片本机 URI 和账号代次只留在原生层。
    val data = JSONObject()
      .put("title", current.content.opt("title"))
      .put("body", current.content.getString("body"))
      .put("dark", current.content.getBoolean("dark"))
      .put("articleId", current.articleId)
      .put("site", current.site.trimEnd('/'))
      .put("version", current.version)
    web.evaluateJavascript("window.showArticle($data)", null)
  }

  /** 按当前快照优先读取本机未上传图片，否则带会话凭据向后台拉取图片内容。 */
  private fun loadImage(current: PreviewSnapshot, fileId: String): WebResourceResponse {
    // 1. 校验文章 ID 和当前快照代次，防止旧请求回写。
    if (!current.articleId.matches(articleIdPattern) || !isCurrent(current)) return missing()

    // 2. 优先读取本机已选图片，缺失时再请求后台接口。
    val uri = current.localImages?.optString(fileId)?.let(Uri::parse)
    val local = uri?.takeIf { it.scheme == "content" }?.let(::readLocal)
    val image = if (local != null) {
      local
    } else {
      val path = "/articles/${current.articleId}/files/$fileId/content"
      val reply = authenticatedRequest(context, current.site, current.generation, ApiNamespace.ADMIN, path, image = true)
      if (reply.endsSession) {
        post {
          if (snapshot === current) onSessionError(emptyMap<String, Any>())
        }
      }
      reply.data as? ArticleImage ?: return missing()
    }

    // 3. 返回结果前再次核对代次，并禁用缓存。
    if (!isCurrent(current)) return missing()
    return WebResourceResponse(
      image.mime, null, 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(image.bytes)
    )
  }

  private fun isCurrent(current: PreviewSnapshot): Boolean =
    snapshot === current && MobileCredentials.load(context).generation == current.generation

  /** 读取本机内容 URI 对应的图片字节。 */
  private fun readLocal(uri: Uri): ArticleImage? {
    return try {
      val resolver = context.contentResolver
      val mime = resolver.getType(uri) ?: return null
      if (mime !in articleImageExtensions) return null
      val bytes = resolver.openInputStream(uri)?.use { it.readArticleImage() } ?: return null
      ArticleImage(mime, bytes)
    } catch (_: IOException) {
      null
    } catch (_: SecurityException) {
      null
    }
  }

  private fun missing() = WebResourceResponse(
    "text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
  )

  /** 销毁预览 WebView 并解绑剪贴板桥接。 */
  fun dispose() {
    snapshot = null
    web.stopLoading()
    web.removeJavascriptInterface("ArticleClipboard")
    removeView(web)
    web.destroy()
  }
}

/**
 * 预览页剪贴板接口
 * 供代码块的复制按钮将文本写入系统剪贴板。
 */
private class ArticleClipboard(private val context: Context) {
  @JavascriptInterface
  fun copy(text: String) {
    context.getSystemService(ClipboardManager::class.java)
      ?.setPrimaryClip(ClipData.newPlainText("代码", text))
  }
}
