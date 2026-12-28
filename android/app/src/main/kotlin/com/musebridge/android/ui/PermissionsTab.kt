// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.musebridge.android.museBridge
import com.musebridge.android.ui.theme.BentoCard
import com.musebridge.android.ui.theme.MuseBridgeTheme
import com.musebridge.android.ui.theme.StatusPill

@Composable
fun PermissionsTab(
    onRequestA11yConsent: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.museBridge
    val colors = MuseBridgeTheme.colors
    val s = MuseStrings.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var refreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val agreed by app.prefs.agreed.collectAsState()
    val paymentProtect by app.prefs.paymentProtect.collectAsState()

    val a11yEnabled = remember(refreshTick) { SystemHelpers.isAccessibilityEnabled(context) }
    val batteryOk = remember(refreshTick) { SystemHelpers.isIgnoringBatteryOptimizations(context) }
    val notifyOk = remember(refreshTick) { SystemHelpers.hasNotifications(context) }
    val micOk = remember(refreshTick) { SystemHelpers.hasMicrophone(context) }

    val notifyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { refreshTick++ }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { refreshTick++ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = s.permPageTitle,
            color = colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = s.permPageDesc,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )

        PermissionBentoCard(
            title = s.perm1Title,
            description = s.perm1Desc,
            ok = a11yEnabled && agreed,
            okText = s.perm1Ok,
            warnText = if (!agreed) s.perm1NeedConsent else s.perm1Off,
            actionText = if (a11yEnabled) s.perm1Manage else s.perm1Enable,
            primaryAction = !a11yEnabled,
            onAction = {
                if (!agreed) onRequestA11yConsent() else SystemHelpers.openAccessibilitySettings(context)
            },
        )

        PermissionBentoCard(
            title = s.perm2Title,
            description = s.perm2Desc,
            ok = batteryOk,
            okText = s.perm2Ok,
            warnText = s.perm2Warn,
            actionText = if (batteryOk) s.perm2View else s.perm2Allow,
            primaryAction = !batteryOk,
            onAction = { SystemHelpers.requestIgnoreBatteryOptimizations(context) },
        )

        BentoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = s.perm3Title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    label = if (notifyOk && micOk) s.perm3AllOk else s.perm3Pending,
                    dotColor = if (notifyOk && micOk) colors.statusOk else colors.statusWarn,
                    backgroundColor = if (notifyOk && micOk) colors.statusOkBg else colors.statusWarnBg,
                    textColor = if (notifyOk && micOk) colors.statusOk else colors.statusWarn,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = s.perm3Desc,
                color = colors.textSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifyOk) {
                            notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            SystemHelpers.openAppSettings(context)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (notifyOk) colors.statusOk.copy(alpha = 0.45f) else colors.border),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp),
                ) {
                    Text(
                        text = if (notifyOk) s.permNotifyOk else s.permNotifyOff,
                        color = if (notifyOk) colors.statusOk else colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                OutlinedButton(
                    onClick = {
                        if (!micOk) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        else SystemHelpers.openAppSettings(context)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (micOk) colors.statusOk.copy(alpha = 0.45f) else colors.border),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp),
                ) {
                    Text(
                        text = if (micOk) s.permMicOk else s.permMicOff,
                        color = if (micOk) colors.statusOk else colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        BentoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.perm4Title,
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = s.perm4Desc,
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = paymentProtect,
                    onCheckedChange = { app.prefs.setPaymentProtect(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.accent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun PermissionBentoCard(
    title: String,
    description: String,
    ok: Boolean,
    okText: String,
    warnText: String,
    actionText: String,
    primaryAction: Boolean,
    onAction: () -> Unit,
) {
    val colors = MuseBridgeTheme.colors
    BentoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            StatusPill(
                label = if (ok) okText else warnText,
                dotColor = if (ok) colors.statusOk else colors.statusWarn,
                backgroundColor = if (ok) colors.statusOkBg else colors.statusWarnBg,
                textColor = if (ok) colors.statusOk else colors.statusWarn,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(text = description, color = colors.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(modifier = Modifier.height(12.dp))
        if (primaryAction) {
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(actionText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, colors.border),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(actionText, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
