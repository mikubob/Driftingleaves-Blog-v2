package xyz.driftingleaves.admin.buildinfo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle

class ReviewWidgetEntryActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val target = intent.data ?: run {
      finish()
      return
    }
    val metro = if (debuggable(this) && !reactReady) {
      developmentPreferences(this).getString("metro", null)
    } else {
      null
    }
    // 开发启动器先载入 Metro，会话恢复后再消费这次点击。
    val uri = if (metro == null) {
      target
    } else {
      coldTarget = target
      Uri.Builder().scheme(target.scheme).authority("expo-development-client")
        .appendQueryParameter("url", metro).build()
    }
    startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(packageName)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    finish()
  }

  companion object {
    @Volatile
    private var reactReady = false

    @Volatile
    private var coldTarget: Uri? = null

    internal fun takeColdTarget(): Map<String, String>? {
      val uri = coldTarget ?: return null
      coldTarget = null
      return mapOf(
        "target" to uri.getQueryParameter("target").orEmpty(),
        "generation" to uri.getQueryParameter("generation").orEmpty()
      )
    }

    internal fun activityIntent(context: Context, uri: Uri): Intent {
      return if (debuggable(context)) {
        Intent(context, ReviewWidgetEntryActivity::class.java).setData(uri)
      } else {
        Intent(Intent.ACTION_VIEW, uri).setPackage(context.packageName)
      }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    internal fun setDevelopmentHost(context: Context, host: String?) {
      if (!debuggable(context)) return
      reactReady = true
      if (!host.isNullOrBlank()) {
        val metro = "http://$host"
        val preferences = developmentPreferences(context)
        if (preferences.getString("metro", null) != metro) {
          preferences.edit().putString("metro", metro).apply()
        }
      }
    }

    private fun debuggable(context: Context): Boolean =
      (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun developmentPreferences(context: Context) =
      context.getSharedPreferences("review-widget-development", Context.MODE_PRIVATE)
  }
}
