package xyz.driftingleaves.admin.buildinfo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * 桌面审核小组件
 * 根据可用宽度和显示偏好展示待审数与今日浏览量，支持手动刷新。
 */
class ReviewWidget : AppWidgetProvider() {
  override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
    ReviewReminders.schedule(context)
    updateAll(context)
  }

  override fun onDeleted(context: Context, ids: IntArray) {
    ReviewReminders.schedule(context)
  }

  override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
    updateAll(context)
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    if (intent.action != refreshAction(context)) return

    val generation = intent.getStringExtra("generation") ?: return
    val result = goAsync()
    try {
      executor.execute {
        try {
          MobileSummary.refresh(context.applicationContext, generation)
        } finally {
          result.finish()
        }
      }
    } catch (_: java.util.concurrent.RejectedExecutionException) {
      result.finish()
    }
  }

  companion object {
    private val executor = Executors.newCachedThreadPool()

    private data class Metric(val key: String, val label: String, val target: String, val color: Int)

    private val metrics = listOf(
      Metric("pendingCommentCount", "待审评论", "comments", R.color.widget_comment),
      Metric("pendingMessageCount", "待审留言", "messages", R.color.widget_message),
      Metric("pageViewCount", "今日浏览", "dashboard", R.color.widget_pv)
    )

    /** 刷新桌面上所有已添加的小组件实例。 */
    internal fun updateAll(context: Context) = synchronized(MobileCredentials) {
      val manager = AppWidgetManager.getInstance(context)
      val ids = ids(context)
      if (ids.isEmpty()) return@synchronized
      val state = MobileSummary.state(context)
      for (id in ids) {
        val options = manager.getAppWidgetOptions(id)
        val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          @Suppress("DEPRECATION")
          options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        } else {
          null
        }
        val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !sizes.isNullOrEmpty()) {
          RemoteViews(sizes.associateWith { render(context, state, isWide(it.width, it.height)) })
        } else {
          val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
          val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
          render(context, state, isWide(width, height))
        }
        manager.updateAppWidget(id, views)
      }
    }

    private fun isWide(width: Float, height: Float): Boolean = width >= 230 && width >= height * 1.9

    /** 根据小组件尺寸和当前摘要状态渲染 RemoteViews。 */
    private fun render(context: Context, state: JSONObject, wide: Boolean): RemoteViews {
      // 1. 绑定根布局点击入口、刷新按钮可见性与刷新广播。
      val views = RemoteViews(context.packageName, R.layout.review_widget)
      val generation = state.optString("generation")
      val status = state.getString("status")
      val signedOut = status == "signedOut"
      val refreshing = status == "refreshing"
      val hidden = !state.optBoolean("showNumbers")
      val asOf = state.optString("asOf")
      val visible = metrics.filter { (wide || it.key != "pageViewCount") && state.has(it.key) }
      views.setOnClickPendingIntent(R.id.widget_root, open(context, "dashboard", generation))
      views.setViewVisibility(R.id.widget_refresh, if (signedOut) View.INVISIBLE else View.VISIBLE)
      views.setViewVisibility(R.id.widget_refresh_icon, if (refreshing) View.INVISIBLE else View.VISIBLE)
      views.setViewVisibility(R.id.widget_loading, if (refreshing) View.VISIBLE else View.GONE)
      val refresh = Intent(context, ReviewWidget::class.java).setAction(refreshAction(context))
        .setData(Uri.parse("widget-refresh:$generation")).putExtra("generation", generation)
      views.setOnClickPendingIntent(R.id.widget_refresh,
        PendingIntent.getBroadcast(context, 0, refresh, PendingIntent.FLAG_IMMUTABLE))
      views.removeAllViews(R.id.widget_metrics)

      // 2. 已登录且允许展示数字时，逐项渲染指标卡片。
      if (!signedOut && !hidden) {
        for (metric in visible) {
          val tile = RemoteViews(context.packageName, R.layout.review_widget_metric)
          tile.setTextViewText(R.id.widget_count, state.getString(metric.key))
          setTextColor(tile, context, R.id.widget_count, metric.color)
          tile.setTextViewText(R.id.widget_metric_label, metric.label)
          tile.setOnClickPendingIntent(R.id.widget_metric, open(context, metric.target, generation))
          views.addView(R.id.widget_metrics, tile)
        }
      }

      // 3. 拼装底部状态提示文案及颜色。
      val note = when {
        signedOut -> "请登录管理会话"
        hidden -> "桌面数字已隐藏"
        asOf.isEmpty() && status == "failed" -> "刷新失败"
        asOf.isEmpty() && refreshing -> "正在刷新"
        asOf.isEmpty() -> "等待刷新"
        visible.isEmpty() && status != "failed" -> "无可展示数字\n${state.getString("statisticsDate")} UTC"
        else -> {
          val label = if (status == "failed") "刷新失败" else "更新于"
          val time = state.getString("lastSuccessAt").substring(11, 19)
          "$label $time\n${state.getString("statisticsDate")} UTC"
        }
      }
      views.setTextViewText(R.id.widget_note, note)
      val noteColor = if (status == "failed" && !hidden) R.color.widget_error else R.color.widget_secondary
      setTextColor(views, context, R.id.widget_note, noteColor)
      return views
    }

    // 由桌面按应用小组件布局时的日夜模式解析文字颜色。
    private fun setTextColor(views: RemoteViews, context: Context, viewId: Int, color: Int) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        views.setColor(viewId, "setTextColor", color)
      } else {
        views.setTextColor(viewId, context.getColor(color))
      }
    }

    private fun component(context: Context) = ComponentName(context, ReviewWidget::class.java)

    internal fun ids(context: Context): IntArray =
      AppWidgetManager.getInstance(context).getAppWidgetIds(component(context))

    /** 查询当前用户的小组件登记、桌面固定支持和实际实例数。 */
    internal fun placement(context: Context): Map<String, Any> {
      val manager = AppWidgetManager.getInstance(context)
      val provider = component(context)
      return mapOf(
        "registered" to manager.installedProviders.any { it.provider == provider },
        "pinSupported" to (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported),
        "count" to manager.getAppWidgetIds(provider).size
      )
    }

    /** 交由当前桌面确认添加，返回值只表示请求是否发出。 */
    internal fun requestPin(context: Context): Boolean {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
      val manager = AppWidgetManager.getInstance(context)
      val provider = component(context)
      if (!manager.isRequestPinAppWidgetSupported || manager.installedProviders.none { it.provider == provider }) {
        return false
      }
      return manager.requestPinAppWidget(provider, null, null)
    }

    /** 构造点击小组件后跳转对应管理页的 PendingIntent。 */
    internal fun open(context: Context, target: String, generation: String): PendingIntent {
      val scheme = context.packageName.replace("xyz.driftingleaves.admin", "driftingleaves-admin").replace('.', '-')
      val uri = Uri.Builder().scheme(scheme).authority("widget-entry")
        .appendQueryParameter("target", target).appendQueryParameter("generation", generation).build()
      val intent = ReviewWidgetEntryActivity.activityIntent(context, uri)
      return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun refreshAction(context: Context) = "${context.packageName}.WIDGET_REFRESH"
  }
}
