package com.family.childapp

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    inner class AndroidTtsBridge {
        @JavascriptInterface
        fun speak(text: String, rate: Float): Boolean {
            if (!ttsReady || text.isBlank()) return false
            runOnUiThread {
                tts?.setSpeechRate(rate.coerceIn(0.5f, 1.5f))
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "eng_${System.currentTimeMillis()}")
            }
            return true
        }

        @JavascriptInterface
        fun stop() {
            runOnUiThread {
                tts?.stop()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.US)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mediaPlaybackRequiresUserGesture = false
            }
            addJavascriptInterface(AndroidTtsBridge(), "AndroidTTS")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (url != null && url.endsWith(".apk")) {
                        Toast.makeText(this@MainActivity, "⬇️ 최신 앱 업데이트를 시작합니다...", Toast.LENGTH_SHORT).show()
                        AppUpdater.downloadAndInstall(
                            activity = this@MainActivity,
                            onProgress = {},
                            onFinish = {}
                        )
                        return true
                    }
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    if (request == null) return
                    runOnUiThread {
                        if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 1002)
                            }
                        }
                        request.grant(request.resources)
                    }
                }
            }
            setDownloadListener { url, _, _, _, _ ->
                if (url.endsWith(".apk") || url.contains("family-child-app.apk")) {
                    Toast.makeText(this@MainActivity, "⬇️ 최신 앱 업데이트를 시작합니다...", Toast.LENGTH_SHORT).show()
                    AppUpdater.downloadAndInstall(
                        activity = this@MainActivity,
                        onProgress = {},
                        onFinish = {}
                    )
                }
            }
            loadUrl(Prefs.WEB_URL)
        }
        root.addView(webView)

        // 우측 하단 작은 부모 설정 진입 버튼 (부모 PIN으로 보호)
        val setupBtn = Button(this).apply {
            text = "⚙️ 부모설정"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC312E81"))
            setPadding(24, 10, 24, 10)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                setMargins(0, 0, 24, 180)
            }
            setOnClickListener { openSetupWithPinCheck() }
        }
        root.addView(setupBtn)
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (Prefs.getChildId(this).isBlank()) {
            startActivity(Intent(this, SetupActivity::class.java))
        } else {
            FamilyMonitorService.start(this)
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun openSetupWithPinCheck() {
        if (Prefs.getChildId(this).isBlank()) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "부모 PIN (기본 3333 / 4444)"
        }
        AlertDialog.Builder(this)
            .setTitle("🔐 부모 설정 확인")
            .setMessage("자녀 폰 관리 설정에 들어가려면 부모 PIN을 입력하세요.")
            .setView(input)
            .setPositiveButton("확인") { _, _ ->
                if (Prefs.isValidParentPin(this, input.text.toString().trim())) {
                    startActivity(Intent(this, SetupActivity::class.java))
                } else {
                    Toast.makeText(this, "PIN이 일치하지 않습니다.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }
}
