// Copyright 2026 MuseBridge contributors
// Portions derived from MuseDive for Android (Copyright 2026 notef).
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.a11y

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.musebridge.android.R
import com.musebridge.android.cue.Notifications
import com.musebridge.android.ui.MainActivity

/**
 * Automatically pauses remote phone control when sensitive payment or banking screens open.
 */
internal object PaymentStop {
    const val ID = 4

    private val sensitivePackages = setOf(
        "com.eg.android.AlipayGphone",
        "com.unionpay",
        "jp.ne.paypay.android.app",
        "com.chinamworld.main",
        "com.icbc",
        "com.cmbchina.ccd.pluto.cmbActivity",
        "cmb.pb",
        "com.chinamworld.bocmbci",
        "com.android.bankabc",
    )

    private val wechatPayClassHints = listOf(
        "Wallet",
        "Pay",
        "Remittance",
        "Mall",
        "LuckyMoney",
    )

    fun matches(type: Int, packageName: CharSequence?, className: CharSequence? = null): Boolean {
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || packageName == null) return false
        val pkg = packageName.toString()
        if (pkg in sensitivePackages) return true
        if (pkg == "com.tencent.mm" && className != null) {
            val cls = className.toString()
            if (wechatPayClassHints.any { cls.contains(it, ignoreCase = true) }) return true
        }
        return false
    }

    fun remind(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val openApp = PendingIntent.getActivity(
            context,
            ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = context.getString(R.string.payment_stop_body)
        manager.notify(
            ID,
            Notification.Builder(context, Notifications.CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_talk)
                .setContentTitle(context.getString(R.string.payment_stop_title))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    fun dismiss(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}
