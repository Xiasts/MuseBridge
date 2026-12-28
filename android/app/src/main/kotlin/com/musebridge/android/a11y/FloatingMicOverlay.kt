// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.a11y

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Params
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.musebridge.android.AppLanguage
import com.musebridge.android.R
import com.musebridge.android.core.cue.TalkPhase
import com.musebridge.android.museBridge
import com.musebridge.android.talk.TalkTrigger
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Clean, draggable floating microphone button hosted in TYPE_ACCESSIBILITY_OVERLAY
 * (no extra SYSTEM_ALERT_WINDOW permission needed).
 *
 * - Tap: start / send a voice turn with Muse.
 * - Drag: move anywhere; snaps cleanly to the left or right screen edge.
 * - Long press: hide immediately (re-enable anytime from Home or Settings).
 */
class FloatingMicOverlay(private val service: PilotAccessibilityService) {
    private val app = service.museBridge
    private val windows by lazy { service.getSystemService(WindowManager::class.java) }
    private val prefs = service.getSharedPreferences("floating_mic_pos", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null

    private var view: MicButtonView? = null
    private var params: Params? = null
    private var phase: TalkPhase = TalkPhase.IDLE

    fun start() {
        stop()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            combine(app.prefs.showFloatingMic, app.status.talk) { show, talkPhase -> show to talkPhase }
                .collect { (show, talkPhase) ->
                    phase = talkPhase
                    if (show) {
                        ensureAttached()
                        view?.invalidate()
                    } else {
                        detach()
                    }
                }
        }
    }

    fun stop() {
        scope?.cancel()
        scope = null
        detach()
    }

    private fun ensureAttached() {
        if (view != null || PilotAccessibilityService.current !== service) return
        val dm = service.resources.displayMetrics
        val sizePx = (52 * dm.density).toInt()
        val marginPx = (10 * dm.density).toInt()
        val snapRight = prefs.getBoolean(KEY_RIGHT, true)
        val yFraction = prefs.getFloat(KEY_Y_FRAC, 0.56f).coerceIn(0.12f, 0.85f)

        val p = Params(
            sizePx,
            sizePx,
            Params.TYPE_ACCESSIBILITY_OVERLAY,
            Params.FLAG_NOT_FOCUSABLE or Params.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (snapRight) (dm.widthPixels - sizePx - marginPx).coerceAtLeast(marginPx) else marginPx
            y = ((dm.heightPixels - sizePx) * yFraction).toInt().coerceIn(marginPx, (dm.heightPixels - sizePx - marginPx).coerceAtLeast(marginPx))
            title = "MuseBridge Mic"
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = Params.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val button = MicButtonView(sizePx, marginPx, p)
        try {
            windows.addView(button, p)
            view = button
            params = p
        } catch (_: WindowManager.BadTokenException) {
            view = null
            params = null
        } catch (_: SecurityException) {
            view = null
            params = null
        } catch (_: WindowManager.InvalidDisplayException) {
            view = null
            params = null
        }
    }

    private fun detach() {
        main.removeCallbacksAndMessages(null)
        view?.let { runCatching { windows.removeViewImmediate(it) } }
        view = null
        params = null
    }

    private inner class MicButtonView(
        private val sizePx: Int,
        private val marginPx: Int,
        private val lp: Params,
    ) : View(service) {
        private val density = resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
        }
        private val micIcon = ContextCompat.getDrawable(service, R.drawable.ic_mic_overlay)?.mutate()

        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var longPressed = false
        private val slop = 8f * density

        private val longPressTask = Runnable {
            if (!dragging) {
                longPressed = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                app.prefs.setShowFloatingMic(false)
                val msg = if (app.prefs.language.value == AppLanguage.EN) {
                    "Floating mic hidden. Re-enable in MuseBridge."
                } else {
                    "已隐藏悬浮麦克风，可在 MuseBridge 主页或设置中重新开启"
                }
                Toast.makeText(service, msg, Toast.LENGTH_SHORT).show()
            }
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isFocusable = false
            elevation = 6f * density
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 2f * density

            val (bgColor, ringColor) = when (phase) {
                TalkPhase.IDLE -> 0xE62563EB.toInt() to 0xCCBFDBFE.toInt()
                TalkPhase.PREPARING, TalkPhase.LISTENING -> 0xF2DC2626.toInt() to 0xFFFECACA.toInt()
                TalkPhase.SENDING, TalkPhase.THINKING -> 0xF2D97706.toInt() to 0xFFFDE68A.toInt()
                TalkPhase.ANSWERING -> 0xF216A34A.toInt() to 0xFFBBF7D0.toInt()
            }

            fillPaint.color = bgColor
            canvas.drawCircle(cx, cy, r, fillPaint)

            borderPaint.color = ringColor
            canvas.drawCircle(cx, cy, r - density, borderPaint)

            val icon = micIcon ?: return
            val iconSize = (24 * density).toInt()
            val left = (width - iconSize) / 2
            val top = (height - iconSize) / 2
            icon.setBounds(left, top, left + iconSize, top + iconSize)
            icon.setTint(Color.WHITE)
            icon.draw(canvas)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    longPressed = false
                    main.removeCallbacks(longPressTask)
                    main.postDelayed(longPressTask, LONG_PRESS_MS)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > slop) {
                        dragging = true
                        main.removeCallbacks(longPressTask)
                    }
                    if (dragging) {
                        val dm = service.resources.displayMetrics
                        val maxX = (dm.widthPixels - sizePx).coerceAtLeast(0)
                        val maxY = (dm.heightPixels - sizePx).coerceAtLeast(0)
                        lp.x = (startX + dx).toInt().coerceIn(0, maxX)
                        lp.y = (startY + dy).toInt().coerceIn(marginPx, maxY)
                        runCatching { windows.updateViewLayout(this, lp) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPressTask)
                    if (dragging) {
                        val dm = service.resources.displayMetrics
                        val snapRight = (lp.x + sizePx / 2) >= dm.widthPixels / 2
                        lp.x = if (snapRight) (dm.widthPixels - sizePx - marginPx).coerceAtLeast(marginPx) else marginPx
                        val denom = (dm.heightPixels - sizePx).coerceAtLeast(1)
                        val frac = (lp.y.toFloat() / denom).coerceIn(0.12f, 0.85f)
                        prefs.edit().putBoolean(KEY_RIGHT, snapRight).putFloat(KEY_Y_FRAC, frac).apply()
                        runCatching { windows.updateViewLayout(this, lp) }
                    } else if (!longPressed && event.actionMasked == MotionEvent.ACTION_UP) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        TalkTrigger.press(service)
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private companion object {
        const val KEY_RIGHT = "snap_right"
        const val KEY_Y_FRAC = "y_fraction"
        const val LONG_PRESS_MS = 550L
    }
}
