package org.pide.bcsr.core.sensing

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import org.pide.bcsr.core.data.BcsrStore
import org.pide.bcsr.core.features.DeviceEvent
import org.pide.bcsr.core.features.FeatureWindow
import org.pide.bcsr.core.features.appSwitchEntropy
import org.pide.bcsr.core.features.checkingSessions
import org.pide.bcsr.core.features.gapFlag
import org.pide.bcsr.core.features.unlockCount

/**
 * Pulls UsageStats events since the last cursor into the encrypted store (FR-03, FR-04, PR-01).
 * Only runs when [G2Signals.USAGE_AND_SCREEN] is true and Usage Access is granted (AC-FR-02 otherwise).
 */
object SensingCollector {
    private const val CURSOR_KEY = "sensing_cursor_ms"
    private const val SALT_KEY = "pkg_salt"
    private const val HEARTBEAT_KEY = "sensing_heartbeat_ms"
    private const val WINDOW_MS = 3_600_000L // 1 h feature window for cold-start

    fun ensureSalt(store: BcsrStore): String {
        store.setting(SALT_KEY)?.let { return it }
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { b -> "%02x".format(b) }
        store.putSetting(SALT_KEY, salt)
        return salt
    }

    /** Returns how many raw rows were written (0 if sensing is off or access denied). */
    fun collect(ctx: Context, store: BcsrStore, nowMs: Long = System.currentTimeMillis()): Int {
        if (!G2Signals.USAGE_AND_SCREEN) return 0
        if (!hasUsageAccess(ctx)) return 0
        val salt = ensureSalt(store)
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return 0
        val cursor = store.setting(CURSOR_KEY)?.toLongOrNull() ?: (nowMs - WINDOW_MS)
        val events = usm.queryEvents(cursor, nowMs)
        val e = UsageEvents.Event()
        var written = 0
        // Pair ACTIVITY_RESUMED → ACTIVITY_PAUSED per package for start/end (AC-FR-03).
        val openTs = mutableMapOf<String, Long>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> openTs[e.packageName] = e.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    val start = openTs.remove(e.packageName) ?: e.timeStamp
                    store.record(
                        "usage_event",
                        listOf("ts", "ts_end", "package_hash", "category"),
                        listOf(start, e.timeStamp, packageHash(e.packageName, salt), appCategory(ctx, e.packageName)),
                    )
                    written++
                }
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    store.record("device_event", listOf("ts", "type"), listOf(e.timeStamp, DeviceEvent.Type.SCREEN_ON.name))
                    written++
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    store.record("device_event", listOf("ts", "type"), listOf(e.timeStamp, DeviceEvent.Type.SCREEN_OFF.name))
                    written++
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    store.record("device_event", listOf("ts", "type"), listOf(e.timeStamp, DeviceEvent.Type.UNLOCK.name))
                    written++
                }
            }
        }
        store.putSetting(CURSOR_KEY, nowMs.toString())
        // Heartbeat for gap_flag (TH-16 / FS-001).
        store.putSetting(HEARTBEAT_KEY, nowMs.toString())
        val prev = store.setting("sensing_heartbeats") ?: ""
        val list = (if (prev.isBlank()) emptyList() else prev.split(',').mapNotNull { it.toLongOrNull() }) + nowMs
        store.putSetting("sensing_heartbeats", list.takeLast(96).joinToString(",")) // ~24 h at 15 min
        return written
    }

    /** Builds a 1 h [FeatureWindow] ending at [nowMs] from stored device/usage events. */
    fun latestWindow(store: BcsrStore, nowMs: Long = System.currentTimeMillis()): FeatureWindow {
        val start = nowMs - WINDOW_MS
        val device = store.deviceEvents(start).mapNotNull { (ts, type) ->
            val t = runCatching { DeviceEvent.Type.valueOf(type) }.getOrNull() ?: return@mapNotNull null
            DeviceEvent(ts, t)
        }
        val categories = store.usageCategories(start)
        val heartbeats = store.setting("sensing_heartbeats")?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        val expected = G2Signals.COLLECTION_INTERVAL_MINUTES * 60_000L
        val values = mapOf(
            "unlock_count" to unlockCount(device, start, WINDOW_MS).toDouble(),
            "checking_sessions" to checkingSessions(device, start, WINDOW_MS).toDouble(),
            "app_switch_entropy" to appSwitchEntropy(categories),
            "night_screen_min" to nightScreenMinutes(device, start, WINDOW_MS, nowMs),
            "longest_session_min" to 0.0, // needs per-app session aggregation; cold-start tolerates 0
            "longest_productivity_min" to 0.0,
            "mobility_still_ratio" to 0.0, // FR-06 optional; 0 until activity is opted in
        )
        return FeatureWindow(
            startMs = start,
            lengthMs = WINDOW_MS,
            values = values,
            z = emptyMap(),
            gapFlag = gapFlag(heartbeats, start, WINDOW_MS, expected),
        )
    }

    /** Screen-on minutes between 00:00 and 05:00 local in the window (rough night_screen_min). */
    internal fun nightScreenMinutes(events: List<DeviceEvent>, startMs: Long, lengthMs: Long, nowMs: Long): Double {
        // Approximate: count SCREEN_ON events in the window during local night hours via epoch — good enough for cold-start.
        // Full duration tracking lands with richer session aggregation; cold-start uses count × 5 min proxy.
        val nightOns = events.count {
            it.type == DeviceEvent.Type.SCREEN_ON &&
                it.ts >= startMs && it.ts < startMs + lengthMs &&
                isLocalNightHour(it.ts)
        }
        return (nightOns * 5).toDouble().coerceAtMost(300.0)
    }

    private fun isLocalNightHour(ts: Long): Boolean {
        val hour = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).hour
        return hour < 5
    }
}
