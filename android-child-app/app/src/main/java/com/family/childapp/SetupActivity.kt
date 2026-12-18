package com.family.childapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SetupActivity : AppCompatActivity() {
    private lateinit var statusView: TextView
    private lateinit var btnUsage: Button
    private lateinit var btnOverlay: Button
    private lateinit var btnBattery: Button
    private lateinit var btnNotif: Button
    private lateinit var btnLocation: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F172A"))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 60, 44, 60)
        }

        val title = TextView(this).apply {
            text = "📱 자녀 폰 초기 설정 & 권한 관리"
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 16)
        }
        layout.addView(title)

        val desc = TextView(this).apply {
            text = "1. 이 스마트폰의 주인(자녀)을 선택하세요.\n2. 아래 필수 권한을 모두 허용하면 부모 폰(웹)에서 앱별 사용 시간 확인 · 앱별 제한 · 위치 조회 · 원격 잠금이 작동합니다."
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 0, 0, 28)
        }
        layout.addView(desc)

        // 자녀 선택 버튼 행
        val childRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 24)
        }
        val btnJuwon = Button(this).apply {
            text = "👦 김주원 폰"
            setOnClickListener {
                Prefs.setChildId(this@SetupActivity, "child1")
                FamilyMonitorService.start(this@SetupActivity)
                FamilyMonitorService.syncNow(this@SetupActivity)
                Toast.makeText(this@SetupActivity, "김주원 폰으로 설정되었습니다.", Toast.LENGTH_SHORT).show()
                refreshStatus()
            }
        }
        val btnJua = Button(this).apply {
            text = "👧 김주아 폰"
            setOnClickListener {
                Prefs.setChildId(this@SetupActivity, "child2")
                FamilyMonitorService.start(this@SetupActivity)
                FamilyMonitorService.syncNow(this@SetupActivity)
                Toast.makeText(this@SetupActivity, "김주아 폰으로 설정되었습니다.", Toast.LENGTH_SHORT).show()
                refreshStatus()
            }
        }
        childRow.addView(btnJuwon, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        childRow.addView(btnJua, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        layout.addView(childRow)

        btnUsage = Button(this).apply {
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
        btnOverlay = Button(this).apply {
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }
        btnBattery = Button(this).apply {
            setOnClickListener {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }
        btnNotif = Button(this).apply {
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ActivityCompat.requestPermissions(
                        this@SetupActivity,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        101
                    )
                }
            }
        }
        btnLocation = Button(this).apply {
            setOnClickListener {
                if (!LocationHelper.hasLocationPermission(this@SetupActivity)) {
                    val perms = arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                    ActivityCompat.requestPermissions(this@SetupActivity, perms, 102)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !LocationHelper.hasBackgroundLocationPermission(this@SetupActivity)) {
                    Toast.makeText(this@SetupActivity, "위치 권한을 [항상 허용]으로 선택해 주세요!", Toast.LENGTH_LONG).show()
                    ActivityCompat.requestPermissions(
                        this@SetupActivity,
                        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                        103
                    )
                } else {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
        }

        listOf(btnUsage, btnOverlay, btnBattery, btnNotif, btnLocation).forEach { btn ->
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 14) }
            layout.addView(btn, lp)
        }

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#FDE68A"))
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        layout.addView(statusView)

        val btnSync = Button(this).apply {
            text = "🔄 지금 즉시 부모 서버와 동기화"
            setOnClickListener {
                if (Prefs.getChildId(this@SetupActivity).isBlank()) {
                    Toast.makeText(this@SetupActivity, "먼저 자녀(주원/주아)를 선택하세요.", Toast.LENGTH_SHORT).show()
                } else {
                    FamilyMonitorService.start(this@SetupActivity)
                    FamilyMonitorService.syncNow(this@SetupActivity)
                    Toast.makeText(this@SetupActivity, "동기화 요청 완료!", Toast.LENGTH_SHORT).show()
                    refreshStatus()
                }
            }
        }
        layout.addView(btnSync, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 24, 0, 12) })

        lateinit var btnUpdateApp: Button
        btnUpdateApp = Button(this).apply {
            text = "⬇️ 최신 앱(APK) 바로 업데이트 (현재 v${AppUpdater.CURRENT_VERSION})"
            setOnClickListener {
                btnUpdateApp.isEnabled = false
                AppUpdater.downloadAndInstall(
                    activity = this@SetupActivity,
                    onProgress = { msg -> btnUpdateApp.text = msg },
                    onFinish = {
                        btnUpdateApp.isEnabled = true
                        btnUpdateApp.text = "⬇️ 최신 앱(APK) 바로 업데이트 (현재 v${AppUpdater.CURRENT_VERSION})"
                    }
                )
            }
        }
        layout.addView(btnUpdateApp, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 12) })

        val btnDone = Button(this).apply {
            text = "✅ 설정 완료 · 가족앱으로 돌아가기"
            setOnClickListener { finish() }
        }
        layout.addView(btnDone, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        scroll.addView(layout)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val hasUsage = UsageHelper.hasUsageStatsPermission(this)
        val hasOverlay = Settings.canDrawOverlays(this)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val hasBattery = pm.isIgnoringBatteryOptimizations(packageName)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val hasLoc = LocationHelper.hasLocationPermission(this)
        val hasBgLoc = LocationHelper.hasBackgroundLocationPermission(this)

        btnUsage.text = "${if (hasUsage) "✅" else "⚠️"} 1. 사용 정보 접근 권한 (앱 사용시간 측정)"
        btnOverlay.text = "${if (hasOverlay) "✅" else "⚠️"} 2. 다른 앱 위에 표시 권한 (시간초과 잠금)"
        btnBattery.text = "${if (hasBattery) "✅" else "⚠️"} 3. 배터리 절전 제외 (백그라운드 유지)"
        btnNotif.text = "${if (hasNotif) "✅" else "⚠️"} 4. 알림 권한 (지킴이 상태 표시)"
        btnLocation.text = when {
            hasLoc && hasBgLoc -> "✅ 5. 위치 권한 (항상 허용 완료)"
            hasLoc -> "⚠️ 5. 위치 권한 (한 번 더 눌러 '항상 허용' 설정)"
            else -> "⚠️ 5. 위치 권한 (위치 확인용 필수)"
        }

        val cfg = Prefs.getControlConfig(this)
        val appLimitsCount = Prefs.getAppLimitsMap(this).size
        val lastSync = Prefs.getLastSyncTime(this)
        val syncStr = if (lastSync > 0L) SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(lastSync)) else "아직 없음"
        val todayBonus = if (cfg.bonusDate == Prefs.todayStr()) cfg.bonusMinutes else 0

        statusView.text = buildString {
            appendLine("• 선택된 자녀: ${Prefs.getChildName(this@SetupActivity)} (${Prefs.getChildId(this@SetupActivity).ifBlank { "미선택" }})")
            appendLine("• 오늘 측정 사용량: ${Prefs.getLastUsedMinutes(this@SetupActivity)}분")
            appendLine("• 일일 제한 시간: ${if (cfg.dailyLimitMinutes > 0) "${cfg.dailyLimitMinutes}분 (+보너스 ${todayBonus}분)" else "무제한"}")
            appendLine("• 앱별 제한 설정: ${appLimitsCount}개 앱")
            appendLine("• 취침 잠금: ${if (cfg.bedtimeEnabled) "ON (${cfg.bedtimeStart} ~ ${cfg.bedtimeEnd})" else "OFF"}")
            appendLine("• 원격 즉시 잠금: ${if (cfg.isLocked) "🔒 잠금 중" else "🔓 해제"}")
            append("• 마지막 동기화: $syncStr")
        }
    }
}
