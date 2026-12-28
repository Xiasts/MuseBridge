// Copyright 2026 MuseBridge contributors
// Portions derived from MuseDive for Android (Copyright 2026 notef).
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android

import android.app.Application
import android.content.Context
import com.musebridge.android.core.command.CommandTrace
import com.musebridge.android.core.cue.TalkPhase
import com.musebridge.android.cue.Notifications
import com.musebridge.android.link.PairingStore
import kotlinx.coroutines.flow.MutableStateFlow

class MuseBridgeApp : Application() {
    val prefs by lazy { AppPrefs(this) }
    val pairing by lazy { PairingStore(this) }
    val status = AppStatus()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }
}

val Context.museBridge: MuseBridgeApp get() = applicationContext as MuseBridgeApp

class AppStatus {
    sealed class Link {
        data object Off : Link()
        data object NotPaired : Link()
        data object Connecting : Link()
        data object Ready : Link()
        data class Retrying(val reason: String) : Link()
        data object PairAgain : Link()
    }

    val link = MutableStateFlow<Link>(Link.Off)
    val vmName = MutableStateFlow<String?>(null)
    val nodeId = MutableStateFlow<String?>(null)
    val talk = MutableStateFlow(TalkPhase.IDLE)
    val heard = MutableStateFlow("")
    val reply = MutableStateFlow("")
    val working = MutableStateFlow(false)
    val banner = MutableStateFlow<Finish?>(null)
    val appInFront = MutableStateFlow(false)
    val trace = CommandTrace()
}

data class Finish(val ok: Boolean, val title: String, val body: String)
