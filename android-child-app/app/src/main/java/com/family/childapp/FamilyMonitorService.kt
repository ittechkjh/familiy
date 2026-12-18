package com.family.childapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import java.util.Calendar
import java.util.concurrent.Executors

class FamilyMonitorService : Service() {
    companion object {
        const val CHANNEL_ID = "family_monitor_channel"
        const val NOTIF_ID = 1001
        const val ACTION_SYNC_NOW = "com.family.childapp.ACTION_SYNC_NOW"

        fun start(ctx: Context) {
            val intent = Intent(ctx, FamilyMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun syncNow(ctx: Context) {
            val intent = Intent(ctx, FamilyMonitorService::class.java).apply {
                action = ACTION_SYNC_NOW
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun evaluateLockReason(ctx: Context, fgPkg: String? = null): String? {
            if (Prefs.isTempUnlocked(ctx)) return null
            // 무제한 해제(항상 허용)된 앱이면 전체 제한/취침/원격 잠금에서도 예외 허용!
            if (!fgPkg.isNullOrBlank() && fgPkg in Prefs.getUnlimitedAppsSet(ctx)) {
                return null
            }
            val cfg = Prefs.getControlConfig(ctx)
            if (cfg.isLocked) {
                return "부모님이 원격으로 스마트폰을 잠갔습니다."
            }
            if (cfg.bedtimeEnabled && isInBedtime(cfg.bedtimeStart, cfg.bedtimeEnd)) {
                return "취침 시간(${cfg.bedtimeStart} ~ ${cfg.bedtimeEnd})에는 스마트폰을 쉴 시간이에요!"
            }
            if (cfg.dailyLimitMinutes > 0) {
                val todayBonus = if (cfg.bonusDate == Prefs.todayStr()) cfg.bonusMinutes else 0
                val allowed = cfg.dailyLimitMinutes + todayBonus
                val used = Prefs.getLastUsedMinutes(ctx)
                if (used >= allowed) {
                    return "오늘 전체 허용 시간(${allowed}분)을 모두 사용했어요! (현재 ${used}분 사용)"
                }
            }
            // 앱별 개별 사용 시간 제한 / 완전 차단 확인 (-1: 완전 차단, >0: 분 제한)
            if (!fgPkg.isNullOrBlank()) {
                val appLimits = Prefs.getAppLimitsMap(ctx)
                val limitForApp = appLimits[fgPkg] ?: 0
                if (limitForApp < 0) {
                    val appName = UsageHelper.getAppLabel(ctx, fgPkg)
                    return "[$appName] 앱은 부모님이 사용을 차단한 앱이에요!"
                }
                if (limitForApp > 0) {
                    val usedForApp = Prefs.getPerAppMinutes(ctx)[fgPkg] ?: 0
                    if (usedForApp >= limitForApp) {
                        val appName = UsageHelper.getAppLabel(ctx, fgPkg)
                        return "[$appName] 오늘 허용 시간(${limitForApp}분)을 모두 사용했어요! (현재 ${usedForApp}분 사용)"
                    }
                }
            }
            return null
        }

        private fun isInBedtime(startStr: String, endStr: String): Boolean {
            val s = parseHHmm(startStr) ?: return false
            val e = parseHHmm(endStr) ?: return false
            val cal = Calendar.getInstance()
            val cur = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            return if (s <= e) {
                cur in s until e
            } else {
                cur >= s || cur < e
            }
        }

        private fun parseHHmm(str: String): Int? {
            val parts = str.trim().split(":")
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            return h * 60 + m
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastSyncMs = 0L
    private var lastMonthlySyncMs = 0L
    private var lastFreshLocMs = 0L
    private var lastLockLaunchMs = 0L

    private val checkRunnable = object : Runnable {
        override fun run() {
            executor.execute { performTick() }
            mainHandler.postDelayed(this, 3000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startSafeForeground("가족 안전 지킴이 실행 중")
        mainHandler.post(checkRunnable)
    }

    private fun startSafeForeground(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (LocationHelper.hasLocationPermission(this)) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIF_ID, notif, type)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SYNC_NOW) {
            startSafeForeground("동기화 중...")
            executor.execute { syncWithFirestore(forceMonthly = true, forceFreshLocation = true) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(checkRunnable)
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun performTick() {
        val childId = Prefs.getChildId(this)
        if (childId.isBlank()) return

        val now = System.currentTimeMillis()
        if (now - lastSyncMs >= 15_000L) {
            lastSyncMs = now
            val needMonthly = (now - lastMonthlySyncMs >= 300_000L)
            syncWithFirestore(forceMonthly = needMonthly)
        }

        if (!Settings.canDrawOverlays(this)) return

        val fgPkg = UsageHelper.getForegroundPackage(this)
        if (UsageHelper.isAllowedDuringLock(this, fgPkg)) return

        val lockReason = evaluateLockReason(this, fgPkg) ?: return
        if (now - lastLockLaunchMs >= 2500L) {
            lastLockLaunchMs = now
            mainHandler.post {
                val i = Intent(this, LockOverlayActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra("lock_reason", lockReason)
                }
                startActivity(i)
            }
        }
    }

    private fun syncWithFirestore(forceMonthly: Boolean = false, forceFreshLocation: Boolean = false) {
        val childId = Prefs.getChildId(this)
        if (childId.isBlank()) return

        val summary = UsageHelper.collectTodayUsage(this)
        Prefs.setLastUsedMinutes(this, summary.totalMinutes)
        Prefs.savePerAppMinutes(this, summary.perAppMinutes)

        var monthlyDailyJson: String? = null
        var monthlyTopAppsJson: String? = null
        var installedAppsJson: String? = null
        if (forceMonthly) {
            val monthly = UsageHelper.collectMonthlyUsage(this)
            monthlyDailyJson = monthly.monthlyDailyJson
            monthlyTopAppsJson = monthly.monthlyTopAppsJson
            installedAppsJson = UsageHelper.collectInstalledApps(this)
            lastMonthlySyncMs = System.currentTimeMillis()
        }

        // 1. 먼저 부모 설정을 가져와 위치 새로고침 요청 여부를 즉시 확인
        val cfg = FirestoreSync.fetchControlConfig(childId)
        if (cfg != null) {
            Prefs.saveControlConfig(this, cfg)
        }

        val lastHandledReq = Prefs.getLastHandledLocationReqAt(this)
        val hasNewLocationRequest = cfg != null && cfg.locationRequestAt > lastHandledReq
        val needPeriodicFreshLoc = (System.currentTimeMillis() - lastFreshLocMs >= 300_000L)

        val location = if (forceFreshLocation || hasNewLocationRequest || needPeriodicFreshLoc) {
            lastFreshLocMs = System.currentTimeMillis()
            if (hasNewLocationRequest && cfg != null) {
                Prefs.setLastHandledLocationReqAt(this, cfg.locationRequestAt)
            }
            LocationHelper.fetchFreshLocation(this)
        } else {
            LocationHelper.getBestLastLocation(this)
        }

        FirestoreSync.uploadUsageReport(
            childId = childId,
            usageDate = Prefs.todayStr(),
            totalUsedMinutes = summary.totalMinutes,
            topAppsJson = summary.topAppsJson,
            monthlyDailyJson = monthlyDailyJson,
            monthlyTopAppsJson = monthlyTopAppsJson,
            installedAppsJson = installedAppsJson,
            location = location
        )

        if (cfg != null) {
            val todayBonus = if (cfg.bonusDate == Prefs.todayStr()) cfg.bonusMinutes else 0
            val limitText = if (cfg.dailyLimitMinutes > 0) " / 제한 ${cfg.dailyLimitMinutes + todayBonus}분" else ""
            val statusText = "${Prefs.getChildName(this)} 오늘 ${summary.totalMinutes}분 사용$limitText"
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(statusText))
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "주원·주아 가족앱 지킴이",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_family)
            .setContentTitle("주원·주아 가족앱")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }
}
