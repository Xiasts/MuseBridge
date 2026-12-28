// Copyright 2026 MuseBridge contributors
// Portions derived from MuseDive for Android (Copyright 2026 notef).
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.a11y

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.musebridge.android.link.MuseLinkService
import com.musebridge.android.museBridge
import com.musebridge.android.talk.TalkActivity
import com.musebridge.android.talk.TalkTrigger

class PilotAccessibilityService : AccessibilityService() {
    val cursor = MuseCursor(this)
    private var floatingMic: FloatingMicOverlay? = null
    @Volatile var lastEventMs: Long = 0
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        PaymentStop.dismiss(this)
        current = this
        lastEventMs = SystemClock.uptimeMillis()
        floatingMic?.stop()
        floatingMic = FloatingMicOverlay(this).also { it.start() }
        val prefs = museBridge.prefs
        if (prefs.agreed.value && prefs.shouldRun && !MuseLinkService.running.value && !MuseLinkService.start(this, withMicrophone = false)) {
            runCatching {
                startActivity(TalkTrigger.intent(this).putExtra(TalkActivity.EXTRA_START_ONLY, true))
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        lastEventMs = SystemClock.uptimeMillis()
        if (current !== this || event == null) return
        val prefs = museBridge.prefs
        if (!prefs.paymentProtect.value || prefs.policy.value.paused) return
        if (!PaymentStop.matches(event.eventType, event.packageName, event.className)) return
        // Gently pause remote automation on sensitive payment/banking screens without revoking accessibility.
        prefs.setPaused(true)
        if (MuseLinkService.running.value) {
            runCatching {
                startService(Intent(this, MuseLinkService::class.java).setAction(MuseLinkService.ACTION_PAUSE))
            }
        }
        runCatching { PaymentStop.remind(this) }
    }

    override fun onInterrupt() = cursor.clear()

    override fun onUnbind(intent: Intent?): Boolean {
        clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }

    private fun clear() {
        floatingMic?.stop()
        floatingMic = null
        cursor.clear()
        if (current === this) current = null
    }

    companion object {
        @Volatile var current: PilotAccessibilityService? = null
            private set
    }
}
