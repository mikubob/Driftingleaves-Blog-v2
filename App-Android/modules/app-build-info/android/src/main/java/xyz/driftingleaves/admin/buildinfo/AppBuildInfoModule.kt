package xyz.driftingleaves.admin.buildinfo

import android.content.Context
import android.view.ViewTreeObserver
import android.view.Window
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.facebook.react.bridge.ReactContext
import com.facebook.react.interfaces.ExtraWindowEventListener
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * 应用信息与主题模块
 * 读取安装包版本和主题偏好，保持主窗口与弹窗的导航栏图标一致。
 */
class AppBuildInfoModule : Module(), ExtraWindowEventListener {
  private var reactContext: ReactContext? = null
  private var lightNavigationIcons = true
  private val modalWindows = mutableMapOf<Window, ViewTreeObserver.OnPreDrawListener>()

  override fun definition() = ModuleDefinition {
    Name("AppBuildInfo")

    Function("getBuildInfo") {
      val context = checkNotNull(appContext.reactContext) { "Android context is unavailable" }
      @Suppress("DEPRECATION")
      val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
      val versionName = checkNotNull(packageInfo.versionName) { "Installed package has no version name" }

      mapOf(
        "versionName" to versionName,
        "buildNumber" to PackageInfoCompat.getLongVersionCode(packageInfo).toString()
      )
    }

    AsyncFunction("getThemePreference") {
      preferences().getString("appearance", null)
    }

    AsyncFunction("setThemePreference") { preference: String ->
      require(preference == "system" || preference == "light" || preference == "dark")
      check(preferences().edit().putString("appearance", preference).commit())
    }

    AsyncFunction("setNavigationBarDarkMode") { isDark: Boolean ->
      lightNavigationIcons = isDark
      if (reactContext == null) {
        reactContext = appContext.reactContext as? ReactContext
        reactContext?.addExtraWindowEventListener(this@AppBuildInfoModule)
      }
      updateNavigationBars()
    }.runOnQueue(Queues.MAIN)

    OnActivityEntersForeground {
      if (reactContext != null) updateNavigationBars()
    }

    OnDestroy {
      reactContext?.removeExtraWindowEventListener(this@AppBuildInfoModule)
      modalWindows.keys.toList().forEach(::onExtraWindowDestroy)
    }
  }

  // React Native 更新 Modal 属性时会按系统主题重设图标，绘制前恢复应用主题。
  override fun onExtraWindowCreate(window: Window) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    val listener = ViewTreeObserver.OnPreDrawListener {
      updateNavigationBar(controller)
      true
    }
    modalWindows[window] = listener
    window.decorView.viewTreeObserver.addOnPreDrawListener(listener)
    updateNavigationBar(controller)
  }

  override fun onExtraWindowDestroy(window: Window) {
    val listener = modalWindows.remove(window) ?: return
    window.decorView.viewTreeObserver.removeOnPreDrawListener(listener)
  }

  private fun updateNavigationBars() {
    appContext.currentActivity?.window?.let(::updateNavigationBar)
    modalWindows.keys.forEach(::updateNavigationBar)
  }

  private fun updateNavigationBar(window: Window) {
    updateNavigationBar(WindowCompat.getInsetsController(window, window.decorView))
  }

  private fun updateNavigationBar(controller: WindowInsetsControllerCompat) {
    if (controller.isAppearanceLightNavigationBars == lightNavigationIcons) {
      controller.isAppearanceLightNavigationBars = !lightNavigationIcons
    }
  }

  private fun preferences() =
    checkNotNull(appContext.reactContext).getSharedPreferences("app-preferences", Context.MODE_PRIVATE)
}
