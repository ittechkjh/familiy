package com.family.childapp

import android.os.Build
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object FirestoreSync {
    private fun docUrl(childId: String): String {
        return "https://firestore.googleapis.com/v1/projects/${Prefs.FIRESTORE_PROJECT_ID}/databases/(default)/documents/family_device_control/$childId"
    }

    fun fetchControlConfig(childId: String): ParentControlConfig? {
        if (childId.isBlank()) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(docUrl(childId)).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
            }
            if (conn.responseCode == 404) {
                return ParentControlConfig()
            }
            if (conn.responseCode !in 200..299) {
                return null
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val root = JSONObject(body)
            val fields = root.optJSONObject("fields") ?: return ParentControlConfig()

            fun getBool(key: String, def: Boolean): Boolean {
                val obj = fields.optJSONObject(key) ?: return def
                return if (obj.has("booleanValue")) obj.optBoolean("booleanValue", def) else def
            }

            fun getInt(key: String, def: Int): Int {
                val obj = fields.optJSONObject(key) ?: return def
                return when {
                    obj.has("integerValue") -> obj.optString("integerValue").toIntOrNull() ?: def
                    obj.has("doubleValue") -> obj.optDouble("doubleValue", def.toDouble()).toInt()
                    else -> def
                }
            }

            fun getLong(key: String, def: Long): Long {
                val obj = fields.optJSONObject(key) ?: return def
                return when {
                    obj.has("integerValue") -> obj.optString("integerValue").toLongOrNull() ?: def
                    obj.has("doubleValue") -> obj.optDouble("doubleValue", def.toDouble()).toLong()
                    else -> def
                }
            }

            fun getStr(key: String, def: String): String {
                val obj = fields.optJSONObject(key) ?: return def
                return if (obj.has("stringValue")) obj.optString("stringValue", def) else def
            }

            ParentControlConfig(
                isLocked = getBool("isLocked", false),
                dailyLimitMinutes = getInt("dailyLimitMinutes", 0),
                bonusMinutes = getInt("bonusMinutes", 0),
                bonusDate = getStr("bonusDate", ""),
                bedtimeEnabled = getBool("bedtimeEnabled", false),
                bedtimeStart = getStr("bedtimeStart", "21:00"),
                bedtimeEnd = getStr("bedtimeEnd", "07:00"),
                lockMessage = getStr("lockMessage", "오늘 스마트폰 사용 시간이 끝났어요! 책 읽고 칭찬스티커 받자 📚"),
                appLimitsJson = getStr("appLimitsJson", "{}"),
                unlimitedAppsJson = getStr("unlimitedAppsJson", "[]"),
                locationRequestAt = getLong("locationRequestAt", 0L)
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun uploadUsageReport(
        childId: String,
        usageDate: String,
        totalUsedMinutes: Int,
        topAppsJson: String,
        monthlyDailyJson: String?,
        monthlyTopAppsJson: String?,
        installedAppsJson: String?,
        location: SimpleLocation?
    ): Boolean {
        if (childId.isBlank()) return false
        var conn: HttpURLConnection? = null
        return try {
            val fieldPaths = mutableListOf(
                "usageDate",
                "totalUsedMinutes",
                "topAppsJson",
                "lastHeartbeatAt",
                "deviceModel",
                "appVersion"
            )
            val fields = JSONObject().apply {
                put("usageDate", JSONObject().put("stringValue", usageDate))
                put("totalUsedMinutes", JSONObject().put("integerValue", totalUsedMinutes.toString()))
                put("topAppsJson", JSONObject().put("stringValue", topAppsJson))
                put("lastHeartbeatAt", JSONObject().put("integerValue", System.currentTimeMillis().toString()))
                put("deviceModel", JSONObject().put("stringValue", "${Build.MANUFACTURER} ${Build.MODEL}".trim()))
                put("appVersion", JSONObject().put("stringValue", AppUpdater.CURRENT_VERSION))
            }

            if (monthlyDailyJson != null && monthlyTopAppsJson != null) {
                fieldPaths.add("monthlyDailyJson")
                fieldPaths.add("monthlyTopAppsJson")
                fields.put("monthlyDailyJson", JSONObject().put("stringValue", monthlyDailyJson))
                fields.put("monthlyTopAppsJson", JSONObject().put("stringValue", monthlyTopAppsJson))
            }

            if (installedAppsJson != null) {
                fieldPaths.add("installedAppsJson")
                fields.put("installedAppsJson", JSONObject().put("stringValue", installedAppsJson))
            }

            if (location != null) {
                fieldPaths.add("lastLat")
                fieldPaths.add("lastLng")
                fieldPaths.add("lastLocationAt")
                fields.put("lastLat", JSONObject().put("doubleValue", location.lat))
                fields.put("lastLng", JSONObject().put("doubleValue", location.lng))
                fields.put("lastLocationAt", JSONObject().put("integerValue", location.timeMs.toString()))
            }

            val mask = fieldPaths.joinToString("&") { "updateMask.fieldPaths=$it" }
            val url = URL("${docUrl(childId)}?$mask")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PATCH"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            val payload = JSONObject().put("fields", fields).toString()
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }
}
