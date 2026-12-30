package com.sprint.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

fun isLandscapeShootingDestination(destination: SprintDestination): Boolean = when (destination) {
    is SprintDestination.Setup,
    is SprintDestination.Confirm,
    is SprintDestination.Capture,
    is SprintDestination.ImportSetup,
    is SprintDestination.Review -> true

    is SprintDestination.Home,
    is SprintDestination.Sites,
    is SprintDestination.History,
    is SprintDestination.HistoryDetail,
    is SprintDestination.Storage,
    is SprintDestination.Settings,
    is SprintDestination.Diagnostics,
    is SprintDestination.Analysis,
    is SprintDestination.Result -> false
}

enum class ScreenOrientationPolicy {
    SensorLandscape,
    Portrait,
}

fun screenOrientationPolicy(destination: SprintDestination): ScreenOrientationPolicy =
    if (isLandscapeShootingDestination(destination)) {
        ScreenOrientationPolicy.SensorLandscape
    } else {
        ScreenOrientationPolicy.Portrait
    }

internal fun findActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        val base = current.baseContext
        if (base === current) break
        current = base
    }
    return current as? Activity
}
