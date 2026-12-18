package com.family.childapp

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class UsageSummary(
    val totalMinutes: Int,
    val topAppsJson: String,
    val perAppMinutes: Map<String, Int>
)

data class MonthlyUsageSummary(
    val monthlyDailyJson: String,
    val monthlyTopAppsJson: String
)

object UsageHelper {
    private val IGNORED_PACKAGES = setOf(
        "com.android.systemui",
        "com.android.launcher",
        "com.android.launcher3",
        "com.sec.android.app.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.miui.home",
        "com.android.settings",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.permissioncontroller"
    )

    fun hasUsageStatsPermission(ctx: Context): Boolean {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun getDefaultLauncherPackage(ctx: Context): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return res?.activityInfo?.packageName
    }

    fun getAppLabel(ctx: Context, pkg: String): String {
        return try {
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            ctx.packageManager.getApplicationLabel(ai).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    fun isAllowedDuringLock(ctx: Context, pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return true
        if (pkg == ctx.packageName) return true
        if (pkg == getDefaultLauncherPackage(ctx)) return true
        if (pkg in IGNORED_PACKAGES) return true
        if (pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui")) return true
        return false
    }

    fun getForegroundPackage(ctx: Context): String? {
        if (!hasUsageStatsPermission(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 60_000L, now)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
            if (isResumed) {
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    fun collectTodayUsage(ctx: Context): UsageSummary {
        if (!hasUsageStatsPermission(ctx)) return UsageSummary(0, "[]", emptyMap())
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        val endMs = System.currentTimeMillis()
        val launcherPkg = getDefaultLauncherPackage(ctx)

        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs) ?: emptyList()
        val perPkgMs = mutableMapOf<String, Long>()
        for (s in stats) {
            val pkg = s.packageName ?: continue
            if (pkg == ctx.packageName || pkg == launcherPkg || pkg in IGNORED_PACKAGES) continue
            if (s.totalTimeInForeground <= 0L) continue
            if (s.lastTimeUsed < startMs) continue
            perPkgMs[pkg] = (perPkgMs[pkg] ?: 0L) + s.totalTimeInForeground
        }

        val perAppMinutes = mutableMapOf<String, Int>()
        val items = perPkgMs.entries
            .map { (pkg, ms) ->
                val minutes = (ms / 60_000L).toInt()
                if (minutes > 0) perAppMinutes[pkg] = minutes
                Triple(pkg, getAppLabel(ctx, pkg), minutes)
            }
            .filter { it.third > 0 }
            .sortedByDescending { it.third }

        val totalMinutes = items.sumOf { it.third }
        val jsonArr = JSONArray()
        items.take(15).forEach { (pkg, name, mins) ->
            jsonArr.put(
                JSONObject().apply {
                    put("pkg", pkg)
                    put("name", name)
                    put("minutes", mins)
                }
            )
        }
        return UsageSummary(totalMinutes, jsonArr.toString(), perAppMinutes)
    }

    fun collectMonthlyUsage(ctx: Context): MonthlyUsageSummary {
        if (!hasUsageStatsPermission(ctx)) return MonthlyUsageSummary("[]", "[]")
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val launcherPkg = getDefaultLauncherPackage(ctx)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)

        val endCal = Calendar.getInstance()
        val startCal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -29)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val stats = usm.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startCal.timeInMillis,
            endCal.timeInMillis
        ) ?: emptyList()

        val dailyMsMap = mutableMapOf<String, Long>()
        val monthlyAppMsMap = mutableMapOf<String, Long>()

        for (s in stats) {
            val pkg = s.packageName ?: continue
            if (pkg == ctx.packageName || pkg == launcherPkg || pkg in IGNORED_PACKAGES) continue
            if (s.totalTimeInForeground <= 0L) continue
            if (s.firstTimeStamp < startCal.timeInMillis - 86_400_000L) continue

            val dateKey = sdf.format(Date(s.firstTimeStamp))
            dailyMsMap[dateKey] = (dailyMsMap[dateKey] ?: 0L) + s.totalTimeInForeground
            monthlyAppMsMap[pkg] = (monthlyAppMsMap[pkg] ?: 0L) + s.totalTimeInForeground
        }

        // 최근 30일 날짜별 배열 생성
        val dailyArr = JSONArray()
        val iterCal = startCal.clone() as Calendar
        for (i in 0 until 30) {
            val key = sdf.format(iterCal.time)
            val mins = ((dailyMsMap[key] ?: 0L) / 60_000L).toInt()
            dailyArr.put(
                JSONObject().apply {
                    put("date", key)
                    put("minutes", mins)
                }
            )
            iterCal.add(Calendar.DAY_OF_YEAR, 1)
        }

        // 최근 30일 앱별 누적 TOP 15
        val appArr = JSONArray()
        monthlyAppMsMap.entries
            .map { (pkg, ms) -> Triple(pkg, getAppLabel(ctx, pkg), (ms / 60_000L).toInt()) }
            .filter { it.third > 0 }
            .sortedByDescending { it.third }
            .take(15)
            .forEach { (pkg, name, mins) ->
                appArr.put(
                    JSONObject().apply {
                        put("pkg", pkg)
                        put("name", name)
                        put("minutes", mins)
                    }
                )
            }

        return MonthlyUsageSummary(dailyArr.toString(), appArr.toString())
    }

    // 스마트폰에 설치된 실행 가능한 모든 앱 목록 수집 (이름 가나다순 정렬)
    fun collectInstalledApps(ctx: Context): String {
        return try {
            val pm = ctx.packageManager
            val launcherPkg = getDefaultLauncherPackage(ctx)
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0)
            val seen = mutableSetOf<String>()
            val list = mutableListOf<Pair<String, String>>()
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == ctx.packageName || pkg == launcherPkg || pkg in IGNORED_PACKAGES) continue
                if (!seen.add(pkg)) continue
                val label = try {
                    ri.loadLabel(pm)?.toString()?.trim()?.ifEmpty { getAppLabel(ctx, pkg) } ?: getAppLabel(ctx, pkg)
                } catch (_: Exception) {
                    getAppLabel(ctx, pkg)
                }
                list.add(pkg to label)
            }
            list.sortBy { it.second.lowercase(Locale.KOREA) }
            val arr = JSONArray()
            list.forEach { (pkg, name) ->
                arr.put(
                    JSONObject().apply {
                        put("pkg", pkg)
                        put("name", name)
                    }
                )
            }
            arr.toString()
        } catch (_: Exception) {
            "[]"
        }
    }
}
