package com.mymind.app.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mymind.app.core.SyncStatus

private const val GITHUB_TOKEN_URL =
    "https://github.com/settings/tokens/new?scopes=gist&description=myMind"

@Composable
fun SettingsScreen(
    uiState: MyMindUiState,
    onBack: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onConnectToken: (token: String, onSuccess: () -> Unit) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onSetWallpaper: () -> Unit,
    onToggleHyperOsLockFallback: (Boolean) -> Unit,
    onDismissError: () -> Unit,
    onReportError: (String) -> Unit
) {
    val context = LocalContext.current
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var showToken by rememberSaveable { mutableStateOf(false) }

    val isSyncing = uiState.syncStatus is SyncStatus.Syncing
    val isSyncError = uiState.syncStatus is SyncStatus.Error
    val canConnect = tokenInput.trim().isNotEmpty() && !isSyncing

    Scaffold(
        containerColor = MyMindColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        ),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MyMindColors.Background)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                        )
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MyMindColors.PrimaryText
                        )
                    }
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        color = MyMindColors.PrimaryText,
                        modifier = Modifier.weight(1f)
                    )
                    SyncStatusPill(
                        status = uiState.syncStatus,
                        onClick = {
                            if (uiState.isGitHubConnected && !isSyncing) {
                                onSyncNow()
                            }
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                HorizontalDivider(color = MyMindColors.BorderSubtle)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!uiState.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MyMindColors.Danger.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MyMindColors.Danger.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MyMindColors.Danger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MyMindColors.PrimaryText,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Dismiss error",
                                tint = MyMindColors.SecondaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // GitHub Sync Section
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MyMindColors.SurfaceCard,
                border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "GitHub Sync",
                            style = MaterialTheme.typography.titleMedium,
                            color = MyMindColors.PrimaryText
                        )
                        Text(
                            text = syncSummaryLabel(uiState.syncStatus),
                            style = MaterialTheme.typography.bodySmall,
                            color = MyMindColors.SecondaryText
                        )
                    }

                    if (uiState.syncStatus is SyncStatus.Error) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MyMindColors.Danger.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, MyMindColors.Danger.copy(alpha = 0.30f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MyMindColors.Danger,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = uiState.syncStatus.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MyMindColors.Danger
                                )
                            }
                        }
                    }

                    if (!uiState.isGitHubConnected || isSyncError) {
                        Button(
                            onClick = onOpenQrScanner,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isSyncing,
                            colors = primaryButtonColors(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan QR Code from Mac")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MyMindColors.BorderSubtle
                            )
                            Text(
                                text = "or enter token manually",
                                style = MaterialTheme.typography.labelSmall,
                                color = MyMindColors.MutedText
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MyMindColors.BorderSubtle
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            GuideStepRow(
                                number = "1.",
                                text = "Open GitHub to create a personal access token (gist scope pre-selected)."
                            )
                            GuideStepRow(
                                number = "2.",
                                text = "Generate the token and copy it."
                            )
                            GuideStepRow(
                                number = "3.",
                                text = "Paste the token below and tap ${if (uiState.isGitHubConnected) "Reconnect" else "Connect"}."
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val browserIntent = Intent(
                                    Intent.ACTION_VIEW,
                                    GITHUB_TOKEN_URL.toUri()
                                )
                                runCatching { context.startActivity(browserIntent) }
                                    .onFailure {
                                        onReportError("Could not open browser. Visit github.com/settings/tokens/new")
                                    }
                            },
                            border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MyMindColors.PrimaryText
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create GitHub Token")
                        }

                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Paste GitHub token (ghp_…)",
                                    color = MyMindColors.MutedText
                                )
                            },
                            visualTransformation = if (showToken) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        imageVector = if (showToken) {
                                            Icons.Outlined.VisibilityOff
                                        } else {
                                            Icons.Outlined.Visibility
                                        },
                                        contentDescription = if (showToken) "Hide token" else "Show token",
                                        tint = MyMindColors.SecondaryText
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (canConnect) {
                                        onConnectToken(tokenInput) { tokenInput = "" }
                                    }
                                }
                            ),
                            colors = myMindTextFieldColors(),
                            shape = RoundedCornerShape(10.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = {
                                    onConnectToken(tokenInput) { tokenInput = "" }
                                },
                                enabled = canConnect,
                                colors = primaryButtonColors(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (uiState.isGitHubConnected) "Reconnect" else "Connect")
                            }
                        }
                    }

                    if (uiState.isGitHubConnected) {
                        if (isSyncError) {
                            HorizontalDivider(color = MyMindColors.BorderSubtle)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onSyncNow,
                                enabled = !isSyncing,
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MyMindColors.PrimaryText
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 1.8.dp,
                                        color = MyMindColors.Accent
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Sync,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isSyncing) "Syncing…" else "Sync Now")
                            }

                            OutlinedButton(
                                onClick = {
                                    tokenInput = ""
                                    onDisconnect()
                                },
                                border = BorderStroke(1.dp, MyMindColors.Danger.copy(alpha = 0.40f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MyMindColors.Danger.copy(alpha = 0.10f),
                                    contentColor = MyMindColors.Danger
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Disconnect")
                            }
                        }

                        if (!isSyncError) {
                            OutlinedButton(
                                onClick = onOpenQrScanner,
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(1.dp, MyMindColors.BorderSubtle),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MyMindColors.SecondaryText
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QrCodeScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan QR Code from Mac")
                            }
                        }
                    }
                }
            }

            // Wallpaper Section
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MyMindColors.SurfaceCard,
                border = BorderStroke(1.dp, MyMindColors.BorderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Wallpaper",
                            style = MaterialTheme.typography.titleMedium,
                            color = MyMindColors.PrimaryText
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(
                                        color = if (uiState.isWallpaperActive) {
                                            MyMindColors.Success
                                        } else {
                                            MyMindColors.MutedText
                                        },
                                        shape = CircleShape
                                    )
                            )
                            Text(
                                text = if (uiState.isWallpaperActive) "Active" else "Inactive",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (uiState.isWallpaperActive) {
                                    MyMindColors.Success
                                } else {
                                    MyMindColors.SecondaryText
                                }
                            )
                        }
                    }

                    Text(
                        text = if (uiState.isWallpaperActive) {
                            "myMind is set as your live wallpaper. You can also reapply it to both lock and home screens."
                        } else {
                            "Set myMind as your live wallpaper and apply it to both home and lock screens."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MyMindColors.SecondaryText
                    )

                    OutlinedButton(
                        onClick = onSetWallpaper,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MyMindColors.BorderStrong),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MyMindColors.PrimaryText
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Wallpaper,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Set as Wallpaper")
                    }

                    HorizontalDivider(color = MyMindColors.BorderSubtle)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "HyperOS Lock Screen Fallback",
                                style = MaterialTheme.typography.titleSmall,
                                color = MyMindColors.PrimaryText
                            )
                            Text(
                                text = "Also update the static lock screen wallpaper on advance in case a HyperOS theme overrides live wallpapers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MyMindColors.SecondaryText
                            )
                        }

                        Switch(
                            checked = uiState.hyperOsLockFallbackEnabled,
                            onCheckedChange = onToggleHyperOsLockFallback,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MyMindColors.OnAccent,
                                checkedTrackColor = MyMindColors.Accent,
                                uncheckedThumbColor = MyMindColors.SecondaryText,
                                uncheckedTrackColor = MyMindColors.SurfaceElevated,
                                uncheckedBorderColor = MyMindColors.BorderStrong
                            )
                        )
                    }
                }
            }

            Text(
                text = "Wallpapers render automatically in #1E1F22 with Lora and rotate when your screen turns off.",
                style = MaterialTheme.typography.bodySmall,
                color = MyMindColors.MutedText,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun GuideStepRow(
    number: String,
    text: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = number,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MyMindColors.Accent
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MyMindColors.SecondaryText
        )
    }
}

private fun syncSummaryLabel(status: SyncStatus): String {
    return when (status) {
        SyncStatus.NotConfigured -> "Not connected"
        SyncStatus.Syncing -> "Syncing…"
        SyncStatus.OfflineSavedLocally -> "Offline — saved locally"
        is SyncStatus.Error -> "Error"
        is SyncStatus.Idle -> "Connected"
    }
}
