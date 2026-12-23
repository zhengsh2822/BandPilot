package io.bandpilot.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 轻量持久化：
 *  - 最近一次强锁记录（跨启动展示「上次强锁」）
 *  - 本机实测频段速度库（扫频/观测的结果，参与推荐加权，不再随进程退出而丢失）
 *  - 当前策略、手动指定的运营商
 */
class BandStore(ctx: Context) {

    private val sp = ctx.getSharedPreferences("bandpilot_store", Context.MODE_PRIVATE)

    var strategy: LockStrategy
        get() = LockStrategy.of(sp.getString("strategy", LockStrategy.BALANCED.key))
        set(v) {
            sp.edit().putString("strategy", v.key).apply()
        }

    /** true = 自动匹配最优策略；用户手动点选策略后变为 false（长按策略条可恢复自动）。 */
    var autoMode: Boolean
        get() = sp.getBoolean("auto_mode", true)
        set(v) {
            sp.edit().putBoolean("auto_mode", v).apply()
        }

    var manualCarrierId: String?
        get() = sp.getString("manual_carrier", null)
        set(v) {
            val e = sp.edit()
            if (v == null) e.remove("manual_carrier") else e.putString("manual_carrier", v)
            e.apply()
        }

    /** 液态玻璃档位：0 关闭 / 1 标准 / 2 极致（默认极致，与 FlClash 录屏演示档位一致；可随时在工具页切换）。 */
    var liquidGlassMode: Int
        get() = sp.getInt("liquid_glass", 2).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("liquid_glass", v.coerceIn(0, 2)).apply()
        }

    /** 「主动扫描测速」进行中标记：立即 commit 落盘；若进程被杀/Activity 销毁残留 true，下次启动回读发现收窄则自动恢复。 */
    var sweepInProgress: Boolean
        get() = sp.getBoolean("sweep_in_progress", false)
        set(v) {
            sp.edit().putBoolean("sweep_in_progress", v).commit()
        }

    fun loadMeasured(): MutableMap<String, Double> {
        val m = LinkedHashMap<String, Double>()
        val raw = sp.getString("measured", null) ?: return m
        runCatching {
            val o = JSONObject(raw)
            for (k in o.keys()) {
                val v = o.optDouble(k, 0.0)
                if (v > 0.0) m[k] = v
            }
        }
        return m
    }

    /** 合并新一轮实测并落盘：同一频段以最新一次实测为准。 */
    fun mergeMeasured(new: Map<String, Double>): MutableMap<String, Double> {
        val cur = loadMeasured()
        cur.putAll(new)
        val o = JSONObject()
        for ((k, v) in cur) o.put(k, v)
        sp.edit().putString("measured", o.toString()).apply()
        return cur
    }

    fun clearMeasured() {
        sp.edit().remove("measured").apply()
    }

    fun saveLastLock(rec: LockRecord?) {
        if (rec == null) {
            sp.edit().remove("last_lock").apply()
            return
        }
        val o = JSONObject().apply {
            put("ts", rec.ts)
            put("carrierId", rec.carrierId)
            put("carrierName", rec.carrierName)
            put("strategyKey", rec.strategyKey)
            put("nrBands", JSONArray(rec.nrBands))
            put("lteBands", JSONArray(rec.lteBands))
            put("primaryRat", rec.primaryRat)
            put("primaryBand", rec.primaryBand)
            put("backendId", rec.backendId)
            put("backendTitle", rec.backendTitle)
            put("ok", rec.ok)
            put("verified", rec.verified)
            put("note", rec.note)
        }
        sp.edit().putString("last_lock", o.toString()).apply()
    }

    fun loadLastLock(): LockRecord? {
        val raw = sp.getString("last_lock", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            LockRecord(
                ts = o.optLong("ts", 0L),
                carrierId = o.optString("carrierId", ""),
                carrierName = o.optString("carrierName", ""),
                strategyKey = o.optString("strategyKey", LockStrategy.BALANCED.key),
                nrBands = intList(o.optJSONArray("nrBands")),
                lteBands = intList(o.optJSONArray("lteBands")),
                primaryRat = o.optString("primaryRat", "NR"),
                primaryBand = o.optInt("primaryBand", -1),
                backendId = o.optString("backendId", ""),
                backendTitle = o.optString("backendTitle", ""),
                ok = o.optBoolean("ok", false),
                verified = o.optBoolean("verified", false),
                note = o.optString("note", ""),
            )
        }.getOrNull()
    }

    private fun intList(a: JSONArray?): List<Int> {
        if (a == null) return emptyList()
        val out = ArrayList<Int>(a.length())
        for (i in 0 until a.length()) out.add(a.optInt(i))
        return out
    }
}
