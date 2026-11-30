package com.linkstreamz.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/**
 * Server-adjusted "now" for calendar-day labels.
 *
 * Re-evaluates when the host returns to the foreground and at the next East
 * Africa Time midnight, so "Today"/"Yesterday"/"N days ago" never goes stale
 * while the screen stays open. The offset itself comes from [ServerClock],
 * which learns it from the feed's HTTP Date header.
 */
@Composable
fun rememberServerNow(): Long {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val now by produceState(ServerClock.now(), resumeTick) {
        while (true) {
            value = ServerClock.now()
            delay(HighlightFooterFormatter.eatMidnightDelayMs(value))
        }
    }
    return now
}
