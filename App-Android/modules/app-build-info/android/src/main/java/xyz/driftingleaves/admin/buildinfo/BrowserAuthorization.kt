package xyz.driftingleaves.admin.buildinfo

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.security.SecureRandom

/** 保存第三方账号绑定流程，进程重启后仍能核对 state。 */
internal object BrowserAuthorization {
  private const val validityMillis = 10 * 60 * 1000L
  private val random = SecureRandom()
  private val nonce = Regex("[A-Za-z0-9_-]{43}")

  /** 根据站点来源返回浏览器授权回跳地址。 */
  fun callbackUrl(origin: String): String = if (origin.startsWith("http://127.0.0.1:")) {
    "driftingleaves-admin-dev:///mobile/complete"
  } else {
    "$origin/mobile/complete"
  }

  /** 生成本次绑定的 state，落盘后返回授权页地址。 */
  @Synchronized
  fun begin(context: Context, origin: String, identity: CredentialState, boundSources: List<String>): String {
    val state = randomValue()
    val session = checkNotNull(identity.session)
    val pending = JSONObject().put("origin", origin).put("state", state)
      .put("expiresAt", System.currentTimeMillis() + validityMillis)
      .put("userId", session.userId).put("generation", identity.generation)
      .put("boundSources", JSONArray(boundSources))
    val page = Uri.parse("$origin/mobile/authorize").buildUpon()
      .appendQueryParameter("state", state)
      .appendQueryParameter("operation", "BIND")
      .appendQueryParameter("userId", session.userId)

    // 原子写入应用私有目录，供回跳后核对。
    val file = file(context)
    val output = file.startWrite()
    try {
      output.write(pending.toString().toByteArray(Charsets.UTF_8))
      file.finishWrite(output)
    } catch (error: java.io.IOException) {
      file.failWrite(output)
      throw error
    }
    return page.build().toString()
  }

  /** 先核对固定回跳地址和 state，再在同一锁内消费本地授权。 */
  @Synchronized
  fun take(context: Context, origin: String, url: String): Pair<JSONObject, Uri>? {
    // 1. 校验回跳基地址和 fragment 中的 state 格式。
    val callback = url.substringBefore('#')
    if (callback != callbackUrl(origin) || '#' !in url) return null
    val params = Uri.parse("https://localhost/?" + url.substringAfter('#'))
    val state = params.getQueryParameters("state").singleOrNull() ?: return null
    if (!state.matches(nonce)) return null

    // 2. 读取本地暂存记录并核对有效期、站点与 state。
    val file = file(context)
    val pending = try {
      JSONObject(file.readFully().toString(Charsets.UTF_8))
    } catch (_: FileNotFoundException) {
      return null
    }
    if (pending.getLong("expiresAt") <= System.currentTimeMillis()) {
      file.delete()
      return null
    }
    if (pending.getString("origin") != origin || pending.getString("state") != state) return null

    // 3. 消费后立即删除本地文件，防止重复使用。
    file.delete()
    return pending to params
  }

  /** 清理未完成的本地浏览器授权记录。 */
  @Synchronized
  fun clear(context: Context) {
    file(context).delete()
  }

  private fun randomValue(): String = encode(ByteArray(32).also(random::nextBytes))

  private fun encode(bytes: ByteArray): String =
    Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

  private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "mobile-admin.browser"))
}
