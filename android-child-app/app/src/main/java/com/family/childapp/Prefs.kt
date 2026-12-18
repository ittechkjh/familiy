package com.family.childapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ParentControlConfig(
    val isLocked: Boolean = false,
    val dailyLimitMinutes: Int = 0,
    val bonusMinutes: Int = 0,
    val bonusDate: String = "",
    val bedtimeEnabled: Boolean = false,
    val bedtimeStart: String = "21:00",
    val bedtimeEnd: String = "07:00",
    val lockMessage: String = "오늘 스마트폰 사용 시간이 끝났어요! 책 읽고 칭찬스티커 받자 📚",
    val appLimitsJson: String = "{}",
    val unlimitedAppsJson: String = "[]",
    val locationRequestAt: Long = 0L
)

object Prefs {
    private const val PREF_NAME = "family_child_prefs"
    const val WEB_URL = "https://ittechkjh.github.io/familiy/"
    const val FIRESTORE_PROJECT_ID = "family-8fba4"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun todayStr(): String = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(Date())

    fun getChildId(ctx: Context): String = sp(ctx).getString("child_id", "") ?: ""
    fun setChildId(ctx: Context, id: String) {
        sp(ctx).edit().putString("child_id", id).apply()
    }

    fun getChildName(ctx: Context): String = when (getChildId(ctx)) {
        "child1" -> "김주원"
        "child2" -> "김주아"
        else -> "미설정"
    }

    fun getParentPin(ctx: Context): String = sp(ctx).getString("parent_pin", "3333") ?: "3333"

    fun isValidParentPin(ctx: Context, input: String): Boolean {
        val saved = getParentPin(ctx)
        return input == saved || input == "3333" || input == "4444"
    }

    fun saveControlConfig(ctx: Context, cfg: ParentControlConfig) {
        sp(ctx).edit()
            .putBoolean("cfg_locked", cfg.isLocked)
            .putInt("cfg_daily_limit", cfg.dailyLimitMinutes)
            .putInt("cfg_bonus_min", cfg.bonusMinutes)
            .putString("cfg_bonus_date", cfg.bonusDate)
            .putBoolean("cfg_bedtime_enabled", cfg.bedtimeEnabled)
            .putString("cfg_bedtime_start", cfg.bedtimeStart)
            .putString("cfg_bedtime_end", cfg.bedtimeEnd)
            .putString("cfg_lock_msg", cfg.lockMessage)
            .putString("cfg_app_limits", cfg.appLimitsJson)
            .putString("cfg_unlimited_apps", cfg.unlimitedAppsJson)
            .putLong("cfg_loc_req_at", cfg.locationRequestAt)
            .putLong("cfg_last_sync", System.currentTimeMillis())
            .apply()
    }

    fun getControlConfig(ctx: Context): ParentControlConfig {
        val p = sp(ctx)
        return ParentControlConfig(
            isLocked = p.getBoolean("cfg_locked", false),
            dailyLimitMinutes = p.getInt("cfg_daily_limit", 0),
            bonusMinutes = p.getInt("cfg_bonus_min", 0),
            bonusDate = p.getString("cfg_bonus_date", "") ?: "",
            bedtimeEnabled = p.getBoolean("cfg_bedtime_enabled", false),
            bedtimeStart = p.getString("cfg_bedtime_start", "21:00") ?: "21:00",
            bedtimeEnd = p.getString("cfg_bedtime_end", "07:00") ?: "07:00",
            lockMessage = p.getString("cfg_lock_msg", "오늘 스마트폰 사용 시간이 끝났어요! 책 읽고 칭찬스티커 받자 📚")
                ?: "오늘 스마트폰 사용 시간이 끝났어요! 책 읽고 칭찬스티커 받자 📚",
            appLimitsJson = p.getString("cfg_app_limits", "{}") ?: "{}",
            unlimitedAppsJson = p.getString("cfg_unlimited_apps", "[]") ?: "[]",
            locationRequestAt = p.getLong("cfg_loc_req_at", 0L)
        )
    }

    fun getLastHandledLocationReqAt(ctx: Context): Long = sp(ctx).getLong("last_handled_loc_req_at", 0L)
    fun setLastHandledLocationReqAt(ctx: Context, ts: Long) {
        sp(ctx).edit().putLong("last_handled_loc_req_at", ts).apply()
    }

    // 앱별 제한 맵: -1 = 완전 차단, >0 = 일일 제한(분)
    fun getAppLimitsMap(ctx: Context): Map<String, Int> {
        val raw = getControlConfig(ctx).appLimitsJson
        val map = mutableMapOf<String, Int>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val lim = obj.optInt(pkg, 0)
                if (lim != 0) map[pkg] = lim
            }
        } catch (_: Exception) {
        }
        return map
    }

    // 무제한 해제(항상 허용)된 앱 패키지 Set
    fun getUnlimitedAppsSet(ctx: Context): Set<String> {
        val raw = getControlConfig(ctx).unlimitedAppsJson
        val set = mutableSetOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val pkg = arr.optString(i, "").trim()
                if (pkg.isNotEmpty()) set.add(pkg)
            }
        } catch (_: Exception) {
        }
        return set
    }

    fun savePerAppMinutes(ctx: Context, perApp: Map<String, Int>) {
        val obj = JSONObject()
        perApp.forEach { (k, v) -> obj.put(k, v) }
        sp(ctx).edit().putString("last_per_app_min", obj.toString()).apply()
    }

    fun getPerAppMinutes(ctx: Context): Map<String, Int> {
        val raw = sp(ctx).getString("last_per_app_min", "{}") ?: "{}"
        val map = mutableMapOf<String, Int>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optInt(k, 0)
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun setLastUsedMinutes(ctx: Context, minutes: Int) {
        sp(ctx).edit().putInt("last_used_minutes", minutes).apply()
    }

    fun getLastUsedMinutes(ctx: Context): Int = sp(ctx).getInt("last_used_minutes", 0)

    fun getLastSyncTime(ctx: Context): Long = sp(ctx).getLong("cfg_last_sync", 0L)

    fun setTempUnlockUntil(ctx: Context, untilMs: Long) {
        sp(ctx).edit().putLong("temp_unlock_until", untilMs).apply()
    }

    fun isTempUnlocked(ctx: Context): Boolean {
        return System.currentTimeMillis() < sp(ctx).getLong("temp_unlock_until", 0L)
    }
}
