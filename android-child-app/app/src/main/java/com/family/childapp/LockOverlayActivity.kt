package com.family.childapp

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class LockOverlayActivity : AppCompatActivity() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val reason = intent.getStringExtra("lock_reason") ?: "스마트폰 사용 시간이 종료되었습니다."
        val cfg = Prefs.getControlConfig(this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#1E1B4B"))
            setPadding(56, 80, 56, 80)
        }

        val iconView = TextView(this).apply {
            text = "🔒"
            textSize = 52f
            gravity = Gravity.CENTER
        }
        val titleView = TextView(this).apply {
            text = "${Prefs.getChildName(this@LockOverlayActivity)} 스마트폰 쉬는 시간!"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 12)
        }
        val msgView = TextView(this).apply {
            text = cfg.lockMessage
            textSize = 15f
            setTextColor(Color.parseColor("#FDE68A"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }
        val reasonView = TextView(this).apply {
            text = reason
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 36)
        }

        val btnOpenFamily = Button(this).apply {
            text = "📖 우리 가족앱 열기 (독서 기록·시간표)"
            setOnClickListener {
                startActivity(
                    Intent(this@LockOverlayActivity, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                )
                finish()
            }
        }

        val btnRefresh = Button(this).apply {
            text = "🔄 부모님 연장/해제 확인하기"
            setOnClickListener {
                executor.execute {
                    val childId = Prefs.getChildId(this@LockOverlayActivity)
                    val latest = FirestoreSync.fetchControlConfig(childId)
                    if (latest != null) {
                        Prefs.saveControlConfig(this@LockOverlayActivity, latest)
                    }
                    val stillLocked = FamilyMonitorService.evaluateLockReason(this@LockOverlayActivity)
                    runOnUiThread {
                        if (stillLocked == null) {
                            Toast.makeText(this@LockOverlayActivity, "🔓 잠금이 해제되었습니다!", Toast.LENGTH_SHORT).show()
                            finish()
                        } else {
                            Toast.makeText(this@LockOverlayActivity, "아직 잠금 상태입니다: $stillLocked", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

        val btnPinUnlock = Button(this).apply {
            text = "🔑 부모 PIN으로 30분 임시 해제"
            setOnClickListener {
                val input = EditText(this@LockOverlayActivity).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                    hint = "부모 PIN 입력"
                }
                AlertDialog.Builder(this@LockOverlayActivity)
                    .setTitle("부모 PIN 임시 해제")
                    .setView(input)
                    .setPositiveButton("해제") { _, _ ->
                        if (Prefs.isValidParentPin(this@LockOverlayActivity, input.text.toString().trim())) {
                            Prefs.setTempUnlockUntil(this@LockOverlayActivity, System.currentTimeMillis() + 30 * 60_000L)
                            Toast.makeText(this@LockOverlayActivity, "30분간 임시 해제되었습니다.", Toast.LENGTH_SHORT).show()
                            finish()
                        } else {
                            Toast.makeText(this@LockOverlayActivity, "PIN이 일치하지 않습니다.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }
        }

        layout.addView(iconView)
        layout.addView(titleView)
        layout.addView(msgView)
        layout.addView(reasonView)
        listOf(btnOpenFamily, btnRefresh, btnPinUnlock).forEach { b ->
            layout.addView(
                b,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 14) }
            )
        }

        setContentView(layout)

        // 뒤로가기 버튼으로 잠금 우회 방지
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 잠금 상태에서는 뒤로가기 무시
            }
        })
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
