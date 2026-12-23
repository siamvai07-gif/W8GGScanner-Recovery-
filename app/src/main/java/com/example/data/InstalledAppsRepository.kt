package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.example.model.InstalledAppRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Discovers apps strictly through supported Android PackageManager visibility rules
 * (<queries> MAIN/LAUNCHER intent filter in AndroidManifest.xml).
 *
 * Listing or launching an app NEVER implies process attachment or memory inspection.
 */
class InstalledAppsRepository(private val context: Context) {

    suspend fun loadVisibleApps(): List<InstalledAppRecord> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seen = mutableSetOf<String>()
        activities.mapNotNull { resolveInfo ->
            val pkgName = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
            if (!seen.add(pkgName)) return@mapNotNull null
            runCatching {
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, 0)
                }
                val appInfo = pkgInfo.applicationInfo
                val label = appInfo?.let { pm.getApplicationLabel(it).toString() } ?: pkgName
                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
                val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val srcReadable = appInfo?.sourceDir?.let { File(it).canRead() } ?: false
                InstalledAppRecord(
                    packageName = pkgName,
                    label = label,
                    versionName = pkgInfo.versionName ?: "unknown",
                    versionCode = vCode,
                    targetSdk = appInfo?.targetSdkVersion ?: 0,
                    minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo?.minSdkVersion ?: 0 else 0,
                    isSystemApp = isSystem,
                    hasLauncherIntent = true,
                    sourceApkReadable = srcReadable
                )
            }.getOrNull()
        }.sortedBy { it.label.lowercase() }
    }

    fun launchApp(packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun getReadableSourceApk(packageName: String): File? {
        val pm = context.packageManager
        return runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            val file = File(appInfo.sourceDir)
            if (file.exists() && file.canRead()) file else null
        }.getOrNull()
    }
}
