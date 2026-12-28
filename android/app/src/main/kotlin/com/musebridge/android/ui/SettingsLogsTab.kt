// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musebridge.android.AppLanguage
import com.musebridge.android.BuildConfig
import com.musebridge.android.ThemeMode
import com.musebridge.android.link.MuseLinkService
import com.musebridge.android.museBridge
import com.musebridge.android.ui.theme.BentoCard
import com.musebridge.android.ui.theme.MuseBridgeTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsLogsTab(
    onOpenQrScanner: () -> Unit,
    onImportJsonFile: () -> Unit,
    onNotify: (Boolean, String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.museBridge
    val colors = MuseBridgeTheme.colors
    val s = MuseStrings.current

    val entries by app.status.trace.entries.collectAsState()
    val themeMode by app.prefs.themeMode.collectAsState()
    val language by app.prefs.language.collectAsState()
    val showFloatingMic by app.prefs.showFloatingMic.collectAsState()
    val savedName by app.prefs.displayName.collectAsState()
    val paired by app.pairing.paired.collectAsState()

    var nameInput by remember(savedName) { mutableStateOf(savedName) }
    var showUnpairDialog by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Recent command execution trace
        BentoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = s.logsTitle,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = s.logsCount(entries.size),
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (entries.isEmpty()) {
                Text(
                    text = s.logsEmpty,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            } else {
                entries.take(15).forEachIndexed { idx, item ->
                    if (idx > 0) {
                        HorizontalDivider(color = colors.border, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.command,
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "${timeFormatter.format(Date(item.atMs))} · ${item.durationMs}ms",
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (item.ok) colors.statusOkBg else colors.statusDangerBg)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = if (item.ok) s.logsOk else item.code,
                                color = if (item.ok) colors.statusOk else colors.statusDangerFg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        // 2. Floating Microphone Button Toggle
        BentoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.floatingMicTitle,
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = s.floatingMicDesc,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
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

        // 3. Language selector
        BentoCard {
            Text(
                text = s.langTitle,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val langOptions = listOf(
                    AppLanguage.ZH to s.langZh,
                    AppLanguage.EN to s.langEn,
                )
                langOptions.forEach { (item, label) ->
                    val selected = language == item
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) colors.bgSurface else Color.Transparent)
                            .clickable { app.prefs.setLanguage(item) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 3. Theme switcher
        BentoCard {
            Text(
                text = s.themeTitle,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgSubtle)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val options = listOf(
                    ThemeMode.SYSTEM to s.themeSystem,
                    ThemeMode.LIGHT to s.themeLight,
                    ThemeMode.DARK to s.themeDark,
                )
                options.forEach { (mode, label) ->
                    val selected = themeMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) colors.bgSurface else Color.Transparent)
                            .clickable { app.prefs.setThemeMode(mode) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 4. Custom device display name
        BentoCard {
            Text(
                text = s.deviceNameTitle,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = s.deviceNameDesc(app.prefs.effectiveDisplayName()),
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(40) },
                    placeholder = { Text(app.prefs.effectiveDisplayName(), fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        app.prefs.setDisplayName(nameInput)
                        MuseLinkService.instance?.restartLink()
                        onNotify(true, s.toastNameSaved)
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(s.btnSave, fontSize = 13.sp)
                }
            }
        }

        // 5. Pairing & Credentials
        BentoCard {
            Text(
                text = s.pairingCardTitle,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = s.pairingCardDesc,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onOpenQrScanner,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Text(s.btnRescan, color = colors.textPrimary, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onImportJsonFile,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, colors.border),
                ) {
                    Text(s.btnImportShort, color = colors.textPrimary, fontSize = 13.sp)
                }
            }
            if (paired) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { showUnpairDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusDangerBg,
                        contentColor = colors.statusDangerFg,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                ) {
                    Text(s.btnUnpair, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 6. About & Open-Source Attribution
        BentoCard {
            Text(
                text = s.aboutTitle,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = s.aboutBody(BuildConfig.VERSION_NAME, BuildConfig.APPLICATION_ID),
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 19.sp,
            )
        }
    }

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text(s.unpairDialogTitle) },
            text = { Text(s.unpairDialogDesc) },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairDialog = false
                        MuseLinkService.quit(context)
                        app.pairing.clear()
                        app.status.vmName.value = null
                        app.status.nodeId.value = null
                        onNotify(true, s.toastUnpaired)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusDangerFg,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(s.unpairConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) {
                    Text(s.cancel)
                }
            },
        )
    }
}
