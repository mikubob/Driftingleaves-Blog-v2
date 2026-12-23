package xyz.driftingleaves.admin.buildinfo

import android.content.Context
import android.util.AtomicFile
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch

/**
 * 工作台与桌面小组件的共享摘要
 * 合并同一账号的刷新请求，写回时核对账号代次并检查待审提醒。
 */
internal object MobileSummary {
  private val counts = listOf("pendingCommentCount", "pendingMessageCount", "pageViewCount")
  private val countPattern = Regex("0|[1-9][0-9]*")
  private val requests = mutableMapOf<String, CountDownLatch>()

  /** 读取当前账号的摘要快照、刷新状态及桌面显示偏好。 */
  fun state(context: Context, generation: String? = null): JSONObject = synchronized(MobileCredentials) {
    val account = MobileCredentials.load(context)
    val session = account.session
    if (session == null || (generation != null && generation != account.generation)) {
      return@synchronized JSONObject().put("status", "signedOut")
    }

    val saved = read(context).takeIf {
      it.optString("generation") == account.generation && it.optString("origin") == session.origin
    } ?: JSONObject()
    saved.put("generation", account.generation)
      .put("origin", session.origin)
      .put("showNumbers", widgetSettings(context).getBoolean(widgetNumbersKey(session), true))
      .put("reminders", ReviewReminders.settings(context))
      .put("status", if (requests.containsKey(account.generation)) "refreshing" else saved.optString("status", "empty"))
  }

  /** 刷新指定账号代次的摘要数据，按账号合并并发请求并触发提醒检查与小组件更新。 */
  fun refresh(context: Context, generation: String) {
    // 1. 工作台、桌面和后台任务按账号合并并发刷新，只发送一次请求。
    val session: Credential
    val completion: CountDownLatch
    val existing: CountDownLatch?
    synchronized(MobileCredentials) {
      val account = MobileCredentials.load(context)
      if (account.generation != generation) return
      session = account.session ?: return
      existing = requests[generation]
      completion = existing ?: CountDownLatch(1).also { requests[generation] = it }
    }
    if (existing != null) {
      existing.await()
      return
    }

    try {
      synchronized(MobileCredentials) { ReviewWidget.updateAll(context) }
      // 2. 在锁外请求并校验摘要，让退出和切换账号仍能进行。
      val reply = request(session.origin, ApiNamespace.MOBILE_ADMIN, "/summary", credential = session)
      val incoming = validate(reply, session)
      synchronized(MobileCredentials) {
        // 3. 在锁内复核账号，保存可用快照；仅对接受的新摘要检查提醒。
        if (MobileCredentials.load(context).generation != generation) return
        if (reply.endsSession || (reply.status == 403 && reply.code == "FORBIDDEN")) {
          MobileCredentials.replace(context, generation, null)
          return
        }

        val previous = read(context).takeIf { it.optString("generation") == generation }
        val previousTime = previous?.optString("asOf").orEmpty()
        val next = when {
          incoming != null && incoming.getString("asOf") >= previousTime ->
            incoming.put("lastSuccessAt", utcTimestamp().format(Date())).put("status", "ready")
          reply.status in listOf(401, 403, 409) -> JSONObject().put("status", "failed")
          else -> (previous ?: JSONObject()).put("status", "failed")
        }
        next.put("origin", session.origin).put("generation", generation)
        val file = file(context)
        val stream = file.startWrite()
        try {
          stream.write(next.toString().toByteArray(Charsets.UTF_8))
          file.finishWrite(stream)
        } catch (error: IOException) {
          file.failWrite(stream)
          throw error
        }
        if (incoming != null && incoming.getString("asOf") >= previousTime) {
          ReviewReminders.check(context, generation, session.origin, reply.data as JSONObject)
        }
      }
    } finally {
      // 4. 唤醒等待同次刷新的调用，统一更新桌面显示。
      synchronized(MobileCredentials) {
        requests.remove(generation)
        completion.countDown()
        ReviewWidget.updateAll(context)
      }
    }
  }

  /** 账号切换或退出时清空旧摘要缓存并刷新桌面小组件。 */
  fun accountChanged(context: Context) {
    file(context).delete()
    ReviewReminders.accountChanged(context)
    ReviewWidget.updateAll(context)
  }

  /** 更新当前账号是否在桌面小组件展示具体数字。 */
  fun setWidgetNumbers(context: Context, generation: String, show: Boolean) = synchronized(MobileCredentials) {
    val account = MobileCredentials.load(context)
    val session = account.session
    check(account.generation == generation && session != null) { "登录账号已变化" }
    check(widgetSettings(context).edit().putBoolean(widgetNumbersKey(session), show).commit()) { "未能保存桌面设置" }
    ReviewWidget.updateAll(context)
  }

  private fun widgetSettings(context: Context) = context.getSharedPreferences("review-widget", Context.MODE_PRIVATE)

  /** 按站点和用户保存桌面数字设置，换号后读取当前账号的偏好。 */
  private fun widgetNumbersKey(session: Credential) = "showNumbers.${session.origin}.${session.userId}"

  /** 校验摘要接口响应的账号归属、UTC 时间格式与计数字段。 */
  private fun validate(reply: ApiReply, session: Credential): JSONObject? {
    if (reply.status != 200 || reply.code != "OK") return null
    val data = reply.data as? JSONObject ?: return null
    val asOf = data.optString("asOf")
    val date = data.optString("statisticsDate")
    val validDate = asOf.startsWith(date) && date.length == 10 && isUtcTimestamp(asOf)
    if (data.opt("userId") != session.userId || !validDate) return null

    val result = JSONObject().put("asOf", asOf).put("statisticsDate", date)
    for (field in counts) {
      if (!data.has(field)) return null
      if (data.isNull(field)) continue
      val count = data.opt(field) as? String ?: return null
      if (!countPattern.matches(count)) return null
      result.put(field, count)
    }
    return result
  }

  /** 校验字符串是否为严格的 24 位 UTC ISO 毫秒时间戳。 */
  fun isUtcTimestamp(value: String): Boolean = value.length == 24 &&
    runCatching { utcTimestamp().parse(value)?.let { utcTimestamp().format(it) } == value }.getOrDefault(false)

  private fun utcTimestamp() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
    isLenient = false
  }

  private fun read(context: Context): JSONObject = try {
    JSONObject(String(file(context).readFully(), Charsets.UTF_8))
  } catch (_: FileNotFoundException) {
    JSONObject()
  } catch (_: JSONException) {
    JSONObject()
  }

  private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "mobile-admin.summary"))
}
