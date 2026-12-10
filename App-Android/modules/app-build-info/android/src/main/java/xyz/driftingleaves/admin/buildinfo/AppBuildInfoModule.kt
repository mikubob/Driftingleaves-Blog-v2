package xyz.driftingleaves.admin.buildinfo

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class AppBuildInfoModule : Module() {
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
  }

  private fun preferences() =
    checkNotNull(appContext.reactContext).getSharedPreferences("app-preferences", Context.MODE_PRIVATE)
}
