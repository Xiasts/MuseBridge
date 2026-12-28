// Copyright 2026 MuseBridge contributors
// Portions derived from MuseDive for Android (Copyright 2026 notef).
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.talk

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.musebridge.android.R
import com.musebridge.android.museBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Quick Settings tile to quickly pause or resume Muse remote control. */
class TalkTileService : TileService() {
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = CoroutineScope(Dispatchers.Main.immediate).launch {
            museBridge.prefs.policy.collectLatest { policy ->
                val tile = qsTile ?: return@collectLatest
                tile.label = getString(R.string.tile_label)
                tile.state = if (policy.paused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(if (policy.paused) R.string.tile_paused else R.string.tile_active)
                }
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        val prefs = museBridge.prefs
        prefs.setPaused(!prefs.policy.value.paused)
    }
}
