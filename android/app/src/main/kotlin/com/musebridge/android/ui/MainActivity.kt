// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musebridge.android.AppLanguage
import com.musebridge.android.ThemeMode
import com.musebridge.android.core.pairing.PairingFile
import com.musebridge.android.link.MuseLinkService
import com.musebridge.android.museBridge
import com.musebridge.android.pairing.PairingImport
import com.musebridge.android.ui.theme.MuseBridgeTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by museBridge.prefs.themeMode.collectAsState()
            val language by museBridge.prefs.language.collectAsState()
            val useDark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(useDark) {
                val style = if (useDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, Color(0xFF0F172A).toArgb())
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            MuseBridgeTheme(themeMode = themeMode) {
                CompositionLocalProvider(LocalUiStrings provides stringsFor(language)) {
                    MuseBridgeRoot(language = language)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        museBridge.status.appInFront.value = true
    }

    override fun onStop() {
        museBridge.status.appInFront.value = false
        super.onStop()
    }
}

@Composable
private fun MuseBridgeRoot(language: AppLanguage) {
    val context = LocalContext.current
    val app = context.museBridge
    val colors = MuseBridgeTheme.colors
    val s = MuseStrings.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableIntStateOf(0) }
    var scannerOpen by remember { mutableStateOf(false) }
    var showA11yConsent by remember { mutableStateOf(false) }
    var feedbackBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val jsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val cur = stringsFor(app.prefs.language.value)
            feedbackBanner = true to cur.verifyingFile
            when (val res = PairingImport.import(context, uri)) {
                is PairingImport.Result.Paired -> {
                    PairingImport.deleteSource(context, uri)
                    app.status.vmName.value = res.vmName
                    feedbackBanner = true to cur.fileImportOk(res.vmName)
                    if (!app.prefs.agreed.value) app.prefs.setAgreed(true)
                    MuseLinkService.start(context, withMicrophone = SystemHelpers.hasMicrophone(context))
                    activeTab = 0
                }
                is PairingImport.Result.Rejected -> {
                    val reason = when (res.reason) {
                        PairingFile.Reason.NOT_JSON -> cur.fileErrNotJson
                        PairingFile.Reason.MISSING_FIELD -> cur.fileErrMissing
                        PairingFile.Reason.HOST_NOT_ALLOWED -> cur.fileErrHost
                        PairingFile.Reason.TOO_LARGE -> cur.fileErrTooLarge
                    }
                    feedbackBanner = false to reason
                }
                PairingImport.Result.AuthFailed -> feedbackBanner = false to cur.fileErrAuth
                PairingImport.Result.NoNetwork -> feedbackBanner = false to cur.fileErrNet
                PairingImport.Result.Storage, PairingImport.Result.Unreadable -> feedbackBanner = false to cur.fileErrRead
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgCanvas)) {
        Scaffold(
            containerColor = colors.bgCanvas,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                        .statusBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("M", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "MuseBridge",
                                    color = colors.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = s.appSubtitle,
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.bgSubtle,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val next = if (language == AppLanguage.ZH) AppLanguage.EN else AppLanguage.ZH
                                        app.prefs.setLanguage(next)
                                    },
                            ) {
                                Text(
                                    text = s.toggleLangButton,
                                    color = colors.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    val next = if (colors.isDark) ThemeMode.LIGHT else ThemeMode.DARK
                                    app.prefs.setThemeMode(next)
                                },
                            ) {
                                Icon(
                                    imageVector = if (colors.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                    contentDescription = s.toggleThemeDesc,
                                    tint = colors.textSecondary,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = colors.border, thickness = 1.dp)
                }
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bgSurface)
                        .navigationBarsPadding(),
                ) {
                    HorizontalDivider(color = colors.border, thickness = 1.dp)
                    NavigationBar(
                        containerColor = colors.bgSurface,
                        tonalElevation = 0.dp,
                    ) {
                        val navColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = colors.accent,
                            selectedTextColor = colors.accent,
                            indicatorColor = colors.accentSoft,
                            unselectedIconColor = colors.textSecondary,
                            unselectedTextColor = colors.textSecondary,
                        )
                        NavigationBarItem(
                            selected = activeTab == 0,
                            onClick = { activeTab = 0 },
                            icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                            label = { Text(s.tabHome, fontSize = 12.sp) },
                            colors = navColors,
                        )
                        NavigationBarItem(
                            selected = activeTab == 1,
                            onClick = { activeTab = 1 },
                            icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                            label = { Text(s.tabPermissions, fontSize = 12.sp) },
                            colors = navColors,
                        )
                        NavigationBarItem(
                            selected = activeTab == 2,
                            onClick = { activeTab = 2 },
                            icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                            label = { Text(s.tabSettings, fontSize = 12.sp) },
                            colors = navColors,
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when (activeTab) {
                    0 -> HomeTab(
                        feedbackBanner = feedbackBanner,
                        onDismissFeedback = { feedbackBanner = null },
                        onOpenQrScanner = { scannerOpen = true },
                        onImportJsonFile = { jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        onGoToPermissions = { activeTab = 1 },
                        onRequestA11yConsent = { showA11yConsent = true },
                    )
                    1 -> PermissionsTab(
                        onRequestA11yConsent = { showA11yConsent = true },
                    )
                    else -> SettingsLogsTab(
                        onOpenQrScanner = { scannerOpen = true },
                        onImportJsonFile = { jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        onNotify = { ok, msg -> feedbackBanner = ok to msg; activeTab = 0 },
                    )
                }
            }
        }

        if (scannerOpen) {
            QrScannerScreen(
                onClose = { scannerOpen = false },
                onPaired = { vmName ->
                    scannerOpen = false
                    app.status.vmName.value = vmName
                    if (!app.prefs.agreed.value) app.prefs.setAgreed(true)
                    MuseLinkService.start(context, withMicrophone = SystemHelpers.hasMicrophone(context))
                    feedbackBanner = true to stringsFor(app.prefs.language.value).qrImportOk(vmName)
                    activeTab = 0
                },
            )
        }
    }

    if (showA11yConsent) {
        AlertDialog(
            onDismissRequest = { showA11yConsent = false },
            title = { Text(s.consentTitle) },
            text = { Text(s.consentBody) },
            confirmButton = {
                Button(
                    onClick = {
                        app.prefs.setAgreed(true)
                        showA11yConsent = false
                        if (!SystemHelpers.isAccessibilityEnabled(context)) {
                            SystemHelpers.openAccessibilitySettings(context)
                        } else if (app.pairing.paired.value && !MuseLinkService.running.value) {
                            MuseLinkService.start(context, withMicrophone = SystemHelpers.hasMicrophone(context))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                ) {
                    Text(s.consentAccept)
                }
            },
            dismissButton = {
                TextButton(onClick = { showA11yConsent = false }) {
                    Text(s.consentDecline)
                }
            },
        )
    }
}
