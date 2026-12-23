package xyz.driftingleaves.admin.buildinfo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 待审提醒管理
 * 分别记录评论和留言队列的最新待审项，切换账号或权限范围后重新确定起点。
 */
internal object ReviewReminders {
  private const val WORK_NAME = "review-summary"
  private val idPattern = Regex("[1-9][0-9]*")

  private enum class Queue(
    val target: String, val label: String, val scope: String,
    val count: String, val window: String, val notificationId: Int
  ) {
    COMMENTS("comments", "待审评论", "commentReviewScope", "pendingCommentCount", "pendingComments", 1),
    MESSAGES("messages", "待审留言", "messageReviewScope", "pendingMessageCount", "pendingMessages", 2);

    val baselineKey get() = "$target.baseline"
    val channel get() = "review-$target"
  }

  /** 同时返回系统通知权限和各队列开关，便于页面区分两种状态。 */
  fun settings(context: Context): JSONObject {
    val settings = preferences(context)
    val result = JSONObject().put("notificationsAllowed", NotificationManagerCompat.from(context).areNotificationsEnabled())
    for (queue in Queue.entries) {
      result.put(queue.target, settings.getBoolean(queue.target, false))
    }
    return result
  }

  /** 切换提醒时清除该队列的旧记录，下次刷新从当前待审项开始比较。 */
  fun setEnabled(context: Context, generation: String, target: String, enabled: Boolean) {
    synchronized(MobileCredentials) {
      val account = MobileCredentials.load(context)
      check(account.session != null && account.generation == generation) { "登录账号已变化" }
      val queue = Queue.entries.first { it.target == target }
      val settings = preferences(context)
      if (settings.getBoolean(target, false) != enabled) {
        check(settings.edit().putBoolean(target, enabled).remove(queue.baselineKey).commit()) { "未能保存提醒设置" }
      }
      val manager = context.getSystemService(NotificationManager::class.java)
      if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(NotificationChannel(queue.channel, queue.label, NotificationManager.IMPORTANCE_DEFAULT))
      }
      if (!enabled) {
        manager.cancel(queue.notificationId)
      }
      schedule(context)
    }
  }

  /** 换号时清除提醒设置和已显示的通知，再判断是否仍需后台刷新。 */
  fun accountChanged(context: Context) {
    check(preferences(context).edit().clear().commit()) { "未能清除提醒设置" }
    val manager = context.getSystemService(NotificationManager::class.java)
    for (queue in Queue.entries) {
      manager.cancel(queue.notificationId)
    }
    schedule(context)
  }

  /** 仅在已登录且有桌面小组件或已开启提醒时保留周期任务。 */
  fun schedule(context: Context) {
    synchronized(MobileCredentials) {
      val settings = preferences(context)
      val needed = MobileCredentials.load(context).session != null &&
        (ReviewWidget.ids(context).isNotEmpty() || Queue.entries.any { settings.getBoolean(it.target, false) })
      val manager = WorkManager.getInstance(context)
      if (needed) {
        val request = PeriodicWorkRequestBuilder<ReviewSummaryWorker>(30, TimeUnit.MINUTES)
          .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
          .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
      } else {
        manager.cancelUniqueWork(WORK_NAME)
      }
    }
  }

  /** 在摘要写回的账号锁内检查新增待审项，避免退出后仍投递通知。 */
  fun check(context: Context, generation: String, origin: String, data: JSONObject) {
    val settings = preferences(context)
    for (queue in Queue.entries) {
      // 1. 跳过关闭的队列；权限撤销时清除基准和已显示的通知。
      if (!settings.getBoolean(queue.target, false)) continue
      val scope = data.optString(queue.scope)
      if (scope != "ALL" && scope != "SELF") {
        if (data.has(queue.scope) && data.isNull(queue.scope)) {
          setEnabled(context, generation, queue.target, false)
        }
        continue
      }
      val count = data.opt(queue.count) as? String ?: continue
      val window = data.optJSONArray(queue.window) ?: continue
      val first = window.optJSONObject(0)
      val time = first?.optString("createTime").orEmpty()
      val id = first?.opt("id") as? String ?: ""
      if (window.length() == 0) {
        if (count != "0") continue
      } else if (count == "0" || !MobileSummary.isUtcTimestamp(time) || !idPattern.matches(id)) {
        continue
      }

      // 2. 为首次检查或权限范围变更记录起点，避免把旧待办当成新增。
      val previous = settings.getString(queue.baselineKey, null)?.split('|').orEmpty()
      val sameScope = previous.getOrNull(0) == generation && previous.getOrNull(1) == scope
      if (!sameScope) {
        context.getSystemService(NotificationManager::class.java).cancel(queue.notificationId)
        check(settings.edit().putString(queue.baselineKey, "$generation|$scope|$time|$id").commit())
        continue
      }
      val oldTime = previous.getOrNull(2).orEmpty()
      val oldId = previous.getOrNull(3).orEmpty()
      // 3. 只对更新的待审项发通知；清空队列或旧项补位时保留已见过的位置。
      val newer = time > oldTime || (time == oldTime &&
        (id.length > oldId.length || (id.length == oldId.length && id > oldId)))
      if (newer) {
        notify(context, queue, generation, origin, count)
        check(settings.edit().putString(queue.baselineKey, "$generation|$scope|$time|$id").commit())
      }
    }
  }

  private fun notify(context: Context, queue: Queue, generation: String, origin: String, count: String) {
    val manager = NotificationManagerCompat.from(context)
    if (!manager.areNotificationsEnabled()) return
    @Suppress("DEPRECATION")
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      Notification.Builder(context, queue.channel)
    } else {
      Notification.Builder(context)
    }
    val notification = builder.setSmallIcon(android.R.drawable.ic_popup_reminder)
      .setContentTitle("有新的${queue.label}")
      .setContentText("${Uri.parse(origin).authority} · 当前待审 $count 条")
      .setContentIntent(ReviewWidget.open(context, queue.target, generation))
      .setAutoCancel(true)
      .setOnlyAlertOnce(true)
      .build()
    manager.notify(queue.notificationId, notification)
  }

  private fun preferences(context: Context) =
    context.getSharedPreferences("review-reminders", Context.MODE_PRIVATE)
}

/**
 * 后台摘要刷新任务
 * 已退出时直接结束，刷新失败时交给系统重新调度。
 */
class ReviewSummaryWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
  override fun doWork(): Result {
    val account = MobileCredentials.load(applicationContext)
    if (account.session == null) return Result.success()
    MobileSummary.refresh(applicationContext, account.generation)
    val status = MobileSummary.state(applicationContext, account.generation).optString("status")
    return if (status == "failed") Result.retry() else Result.success()
  }
}
