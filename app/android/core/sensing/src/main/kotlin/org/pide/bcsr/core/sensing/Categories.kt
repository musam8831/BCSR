package org.pide.bcsr.core.sensing

import android.content.Context
import android.content.pm.ApplicationInfo

/** App category name only (FR-07, PR-01). Unknown → "other"; lookup failure → "unknown". No network. */
fun appCategory(ctx: Context, pkg: String): String = try {
    when (ctx.packageManager.getApplicationInfo(pkg, 0).category) {
        ApplicationInfo.CATEGORY_GAME -> "game"
        ApplicationInfo.CATEGORY_AUDIO -> "audio"
        ApplicationInfo.CATEGORY_VIDEO -> "video"
        ApplicationInfo.CATEGORY_IMAGE -> "image"
        ApplicationInfo.CATEGORY_SOCIAL -> "social"
        ApplicationInfo.CATEGORY_NEWS -> "news"
        ApplicationInfo.CATEGORY_MAPS -> "maps"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
        else -> "other"
    }
} catch (_: Exception) {
    "unknown"
}
