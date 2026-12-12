package org.pide.bcsr

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.pide.bcsr.core.data.BcsrStore
import org.pide.bcsr.core.data.Retention
import org.pide.bcsr.core.inference.ColdStartRules
import org.pide.bcsr.core.inference.ContextState
import org.pide.bcsr.core.inference.StateEstimate
import org.pide.bcsr.core.policy.Decision
import org.pide.bcsr.core.policy.TimingSettings
import org.pide.bcsr.core.policy.decide
import org.pide.bcsr.core.policy.salahTimes
import org.pide.bcsr.core.sensing.G2Signals
import org.pide.bcsr.core.sensing.SensingCollector
import org.pide.bcsr.core.sensing.hasUsageAccess
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** ARC-04 `json` columns hold real JSON, so the export (FR-25) parses (T-M5-019 SN-04). NaN/Infinity become null (RFC 8259). */
internal fun jsonOf(values: Map<String, Double>): String =
    JsonObject(values.mapValues { (_, v) -> if (v.isFinite()) JsonPrimitive(v) else JsonNull }).toString()

/**
 * Sensing runs only with the disclosure accepted (AC-FR-02), while not paused (AC-FR-26: no new events until resume),
 * and only for G2-enabled signals (D-016). The pause is a stored setting, so it survives a restart.
 */
internal fun shouldCollect(consented: Boolean, paused: Boolean): Boolean = consented && !paused && G2Signals.USAGE_AND_SCREEN

const val CHECK_IN_THRESHOLD = 0.6 // proposed default for FR-14; tuned against EP-001 S2 in the pilot
const val DAILY_CAP = 4
const val MIN_GAP_MINUTES = 120L // proposed default for the "N minutes" of AC-FR-14; tuned against EP-001 S2 in the pilot
/** Extra on the notification intent: open the check-in, not Home (UX-02). */
const val EXTRA_OPEN_CHECK_IN = "open_check_in"

/**
 * Whether a check-in may be posted now (FR-14, FR-21, SAF-01 §3). Pure, so it is unit-tested.
 * No prompt for a calm estimate, below the threshold, while paused, within [MIN_GAP_MINUTES] of the last one, or within 24 h after the safety screen.
 */
fun mayPostCheckIn(
    estimate: StateEstimate?,
    now: LocalDateTime,
    nowMs: Long,
    sentToday: Int,
    salah: List<LocalTime>,
    quietStart: LocalTime,
    quietEnd: LocalTime,
    paused: Boolean,
    quietAfterSafetyUntil: Long,
    lastCheckInMs: Long = 0,
): Boolean {
    if (estimate == null || paused || nowMs < quietAfterSafetyUntil) return false
    if (lastCheckInMs > 0 && nowMs - lastCheckInMs < MIN_GAP_MINUTES * 60_000) return false // 0 = none yet
    val top = estimate.top
    if (top == ContextState.CALM || estimate.probs.getValue(top) < CHECK_IN_THRESHOLD) return false
    return decide(now, sentToday, salah, TimingSettings(quietStart, quietEnd, salahBufferMinutes = 15, dailyCap = DAILY_CAP)) == Decision.Allow
}

/**
 * The gate (FR-14, FR-21) and the notification in one place, so an emulator test can drive it with a chosen clock (TC-FR-21-04).
 * A check-in counts toward the daily cap and the minimum gap only if it was really shown (no notification permission = not shown).
 */
internal fun postCheckInIfAllowed(context: Context, s: AppSettings, estimate: StateEstimate, localNow: LocalDateTime, nowMs: Long): Boolean {
    val salah = salahTimes(localNow.toLocalDate(), s.city, asr = s.asr)
    val allowed = mayPostCheckIn(
        estimate, localNow, nowMs, s.checkInsSentToday, salah,
        s.quietStart, s.quietEnd, s.paused, s.quietAfterSafetyUntil, s.lastCheckInMs,
    )
    if (!allowed || !CheckInWorker.post(context)) return false
    s.checkInsSentToday = s.checkInsSentToday + 1
    s.lastCheckInMs = nowMs
    return true
}

/**
 * Every 15 minutes: collect sensing (T-M5-003), estimate the latest feature window, post a neutral check-in if allowed.
 * If Usage Access was declined, sensing writes nothing and no passive estimate is produced (AC-FR-02).
 */
class CheckInWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as BcsrApp).container ?: return Result.success() // locked store: nothing to do
        val s = c.settings()
        val now = System.currentTimeMillis()
        BcsrStore.purgeExports(java.io.File(applicationContext.cacheDir, "export"), now)
        try {
            if (Retention.due(s.lastRetentionMs, now)) {
                c.store.runRetention(now)
                s.lastRetentionMs = now
            }
            // T-M5-003: only G2 Conditional-enabled signals (FR-03/FR-04); no schedule if user declined sensing.
            if (shouldCollect(s.sensingConsented, s.paused) && hasUsageAccess(applicationContext)) {
                SensingCollector.collect(applicationContext, c.store, now)
                val window = SensingCollector.latestWindow(c.store, now)
                c.store.record(
                    "feature_window",
                    listOf("ts", "length_ms", "json", "gap_flag"),
                    listOf(window.startMs, window.lengthMs, jsonOf(window.values), if (window.gapFlag) 1 else 0),
                )
                val estimate = ColdStartRules().estimate(window)
                c.store.record(
                    "state_estimate",
                    listOf("ts", "model_version", "json"),
                    listOf(now, estimate.modelVersion, jsonOf(estimate.probs.mapKeys { it.key.id })),
                )
                val today = LocalDate.now().toString()
                if (s.checkInDay != today) {
                    s.checkInDay = today
                    s.checkInsSentToday = 0
                }
                postCheckInIfAllowed(applicationContext, s, estimate, LocalDateTime.now(), now)
            }
        } catch (e: IllegalStateException) {
            return Result.retry() // store closed by a delete-all during this run
        }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "check-in", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CheckInWorker>(G2Signals.COLLECTION_INTERVAL_MINUTES, TimeUnit.MINUTES).build(),
        )

        /** Posts the check-in: a question, no feeling named, private on the lock screen (TH-06). */
        fun post(context: Context): Boolean {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("checkin", context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_CHECK_IN, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(1, NotificationCompat.Builder(context, "checkin")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentText(context.getString(R.string.notif_text))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
            return true
        }
    }
}
