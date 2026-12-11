package org.pide.bcsr.core.sensing

/**
 * Signals enabled after G2 Conditional go (D-016, gates/G2.md §2).
 * Absolute "Go" still waits on T-M5-014 device evidence; Conditional enables only these.
 */
object G2Signals {
    /** FR-03 / FR-04 — UsageStatsManager (disclosure + Usage Access required). */
    const val USAGE_AND_SCREEN = true

    /** FR-05 — NotificationListener: off until a later Go; CI forbids the binding. */
    const val NOTIFICATION_COUNTS = false

    /** FR-06 — Activity Recognition Transition API: optional behind runtime permission + setting. */
    const val ACTIVITY_OPTIONAL = true

    const val COLLECTION_INTERVAL_MINUTES = 15L
}
