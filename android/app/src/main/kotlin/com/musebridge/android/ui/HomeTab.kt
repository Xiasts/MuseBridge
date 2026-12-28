// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musebridge.android.AppStatus
import com.musebridge.android.core.cue.TalkPhase
import com.musebridge.android.link.MuseLinkService
import com.musebridge.android.museBridge
import com.musebridge.android.pairing.BlePairingPeripheral
import com.musebridge.android.talk.TalkTrigger
import com.musebridge.android.ui.theme.BentoCard
import com.musebridge.android.ui.theme.MuseBridgeTheme
import com.musebridge.android.ui.theme.StatusPill

@Composable
fun HomeTab(
    feedbackBanner: Pair<Boolean, String>?,
    onDismissFeedback: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onImportJsonFile: () -> Unit,
    onGoToPermissions: () -> Unit,
    onRequestA11yConsent: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.museBridge
    val colors = MuseBridgeTheme.colors
    val s = MuseStrings.current

    val paired by app.pairing.paired.collectAsState()
    val link by app.status.link.collectAsState()
    val vmName by app.status.vmName.collectAsState()
    val nodeId by app.status.nodeId.collectAsState()
    val running by MuseLinkService.running.collectAsState()
    val policy by app.prefs.policy.collectAsState()
    val agreed by app.prefs.agreed.collectAsState()
    val displayName by app.prefs.displayName.collectAsState()
    val showFloatingMic by app.prefs.showFloatingMic.collectAsState()
    val talkPhase by app.status.talk.collectAsState()
    val heard by app.status.heard.collectAsState()
    val reply by app.status.reply.collectAsState()
    val working by app.status.working.collectAsState()
    val finishBanner by app.status.banner.collectAsState()

    val a11yEnabled = SystemHelpers.isAccessibilityEnabled(context)
    val batteryOk = SystemHelpers.isIgnoringBatteryOptimizations(context)

    var showBleFallback by remember { mutableStateOf(false) }
    var sdkToken by remember { mutableStateOf("") }
    var blePeripheral by remember { mutableStateOf<BlePairingPeripheral?>(null) }
    val bleState = blePeripheral?.state?.collectAsState()?.value ?: BlePairingPeripheral.State.Idle

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.all { it } && sdkToken.isNotBlank()) {
            blePeripheral?.stop()
            blePeripheral = BlePairingPeripheral(context, sdkToken.trim()).also { it.start() }
        }
    }

    DisposableEffect(Unit) {
        onDispose { blePeripheral?.stop() }
    }

    val effectiveName = remember(displayName) { app.prefs.effectiveDisplayName() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (feedbackBanner != null) {
            val (ok, msg) = feedbackBanner
            BentoCard(
                padding = 12.dp,
                containerColor = if (ok) colors.statusOkBg else colors.statusDangerBg,
                borderColor = if (ok) colors.statusOk.copy(alpha = 0.35f) else colors.statusDangerFg.copy(alpha = 0.35f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (ok) colors.statusOk else colors.statusDangerFg,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = msg,
                        color = if (ok) colors.statusOk else colors.statusDangerFg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissFeedback, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = s.close,
                            tint = if (ok) colors.statusOk else colors.statusDangerFg,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (finishBanner != null) {
            val notice = finishBanner!!
            BentoCard(
                padding = 12.dp,
                containerColor = colors.bgSubtle,
                borderColor = colors.border,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = notice.title,
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (notice.body.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = notice.body, color = colors.textSecondary, fontSize = 12.sp)
                        }
                    }
                    IconButton(onClick = { app.status.banner.value = null }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = s.close, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // 1. Primary Connection Status Bento Card
        BentoCard {
            val (statusLabel, dotColor, badgeBg, badgeFg) = when {
                !paired -> Quad(s.statusUnpaired, colors.statusWarn, colors.statusWarnBg, colors.statusWarn)
                link is AppStatus.Link.Ready && policy.paused -> Quad(s.statusReadyPaused, colors.statusWarn, colors.statusWarnBg, colors.statusWarn)
                link is AppStatus.Link.Ready -> Quad(s.statusReady, colors.statusOk, colors.statusOkBg, colors.statusOk)
                link is AppStatus.Link.Connecting -> Quad(s.statusConnecting, colors.accent, colors.accentSoft, colors.accent)
                link is AppStatus.Link.Retrying -> Quad(s.statusRetrying, colors.statusWarn, colors.statusWarnBg, colors.statusWarn)
                link is AppStatus.Link.PairAgain -> Quad(s.statusPairAgain, colors.statusDangerFg, colors.statusDangerBg, colors.statusDangerFg)
                else -> Quad(s.statusPairedIdle, colors.textSecondary, colors.bgSubtle, colors.textSecondary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(label = statusLabel, dotColor = dotColor, backgroundColor = badgeBg, textColor = badgeFg)
                if (working) {
                    StatusPill(
                        label = s.badgeWorking,
                        dotColor = colors.accent,
                        backgroundColor = colors.accentSoft,
                        textColor = colors.accent,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = effectiveName,
                color = colors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            val subtitle = when {
                !paired -> s.homeHintUnpaired
                link is AppStatus.Link.Retrying -> s.homeHintRetrying((link as AppStatus.Link.Retrying).reason)
                vmName != null -> s.homeHintVm(vmName!!)
                else -> s.homeHintReadyToConnect
            }
            Text(text = subtitle, color = colors.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)

            if (nodeId != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = s.nodeIdPrefix(nodeId!!),
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }

            if (paired) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (running) {
                        Button(
                            onClick = { MuseLinkService.quit(context) },
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.statusDangerBg,
                                contentColor = colors.statusDangerFg,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(s.btnDisconnect, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    } else {
                        Button(
                            onClick = {
                                if (!agreed) {
                                    onRequestA11yConsent()
                                } else {
                                    MuseLinkService.start(context, withMicrophone = SystemHelpers.hasMicrophone(context))
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = Color.White,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(s.btnConnect, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // 2. Unpaired onboarding OR Paired quick actions
        if (!paired) {
            BentoCard {
                Text(
                    text = s.importCardTitle,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = s.importCardDesc,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onOpenQrScanner,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = s.btnScanQr,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onImportJsonFile,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = s.btnImportJson,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            BentoCard(padding = 14.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showBleFallback = !showBleFallback },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(s.bleFallbackTitle, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    Icon(
                        imageVector = if (showBleFallback) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.textSecondary,
                    )
                }
                if (showBleFallback) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = s.bleFallbackDesc,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = sdkToken,
                        onValueChange = { sdkToken = it },
                        label = { Text(s.bleTokenLabel) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val bleRunning = bleState is BlePairingPeripheral.State.Advertising || bleState is BlePairingPeripheral.State.Connected
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val bleText = when (bleState) {
                            BlePairingPeripheral.State.Idle -> s.bleIdle
                            BlePairingPeripheral.State.Advertising -> s.bleAdv
                            BlePairingPeripheral.State.Connected -> s.bleConn
                            is BlePairingPeripheral.State.Paired -> s.blePaired(bleState.vmName)
                            is BlePairingPeripheral.State.Failed -> s.bleFailed(bleState.reason)
                        }
                        Text(bleText, color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (bleRunning) {
                                    blePeripheral?.stop()
                                    blePeripheral = null
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !SystemHelpers.hasBlePermissions(context)) {
                                    blePermLauncher.launch(
                                        arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT),
                                    )
                                } else if (sdkToken.isNotBlank()) {
                                    blePeripheral?.stop()
                                    blePeripheral = BlePairingPeripheral(context, sdkToken.trim()).also { it.start() }
                                }
                            },
                            enabled = bleRunning || sdkToken.isNotBlank(),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (bleRunning) colors.statusDangerBg else colors.accent,
                                contentColor = if (bleRunning) colors.statusDangerFg else Color.White,
                            ),
                        ) {
                            Text(if (bleRunning) s.btnStop else s.btnStartAdv, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoCard(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (!agreed) onRequestA11yConsent() else TalkTrigger.press(context)
                        },
                    padding = 14.dp,
                ) {
                    val talkActive = talkPhase != TalkPhase.IDLE
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (talkActive) colors.accent else colors.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = if (talkActive) Color.White else colors.accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(s.talkTitle, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(2.dp))
                    val phaseLabel = when (talkPhase) {
                        TalkPhase.IDLE -> s.talkIdleHint
                        TalkPhase.PREPARING -> s.talkPreparing
                        TalkPhase.LISTENING -> s.talkListening
                        TalkPhase.SENDING -> s.talkSending
                        TalkPhase.THINKING -> s.talkThinking
                        TalkPhase.ANSWERING -> s.talkAnswering
                    }
                    Text(phaseLabel, color = if (talkActive) colors.accent else colors.textSecondary, fontSize = 12.sp)
                }

                BentoCard(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { app.prefs.setPaused(!policy.paused) },
                    padding = 14.dp,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (policy.paused) colors.statusWarnBg else colors.statusOkBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (policy.paused) Icons.Rounded.PauseCircle else Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = if (policy.paused) colors.statusWarn else colors.statusOk,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(s.protectTitle, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (policy.paused) s.protectPausedHint else s.protectActiveHint,
                        color = if (policy.paused) colors.statusWarn else colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }

            // Floating microphone button visibility toggle
            BentoCard(padding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (showFloatingMic) colors.accentSoft else colors.bgSubtle),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = if (showFloatingMic) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = s.floatingMicTitle,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (a11yEnabled) s.floatingMicDesc else s.floatingMicNeedA11y,
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Switch(
                        checked = showFloatingMic,
                        onCheckedChange = { app.prefs.setShowFloatingMic(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accent,
                        ),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                MicColorLegendRow()
            }

            if (heard.isNotBlank() || reply.isNotBlank()) {
                BentoCard(padding = 14.dp) {
                    Text(s.recentVoiceTitle, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    if (heard.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(s.youSaid(heard), color = colors.textPrimary, fontSize = 13.sp)
                    }
                    if (reply.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(s.museSaid(reply), color = colors.accent, fontSize = 13.sp)
                    }
                }
            }

            if (!a11yEnabled || !batteryOk) {
                BentoCard(
                    padding = 14.dp,
                    containerColor = colors.statusWarnBg,
                    borderColor = colors.statusWarn.copy(alpha = 0.35f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = colors.statusWarn, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.permBannerTitle, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            val missing = buildList {
                                if (!a11yEnabled) add(s.permNameA11y)
                                if (!batteryOk) add(s.permNameBattery)
                            }.joinToString(" / ")
                            Text(s.permMissingPrefix(missing), color = colors.textSecondary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onGoToPermissions,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.statusWarn.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(s.btnGoEnable, color = colors.statusWarn, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MicColorLegendRow() {
    val colors = MuseBridgeTheme.colors
    val s = MuseStrings.current
    val items = listOf(
        Color(0xFF2563EB) to s.micColorIdle,
        Color(0xFFDC2626) to s.micColorListening,
        Color(0xFFD97706) to s.micColorThinking,
        Color(0xFF16A34A) to s.micColorSpeaking,
    )
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSubtle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (dot, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dot),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = label,
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
