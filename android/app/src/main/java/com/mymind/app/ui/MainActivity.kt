package com.mymind.app.ui

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mymind.app.core.MyMindStorage
import com.mymind.app.core.OkHttpGitHubGistClient
import com.mymind.app.sync.EncryptedTokenStore
import com.mymind.app.sync.SyncWorker
import com.mymind.app.wallpaper.MyMindWallpaperService

private enum class AppRoute {
    MAIN,
    SETTINGS,
    QR_SCANNER
}

class MainActivity : ComponentActivity() {

    private val viewModel: MyMindViewModel by viewModels {
        val appContext = applicationContext
        MyMindViewModel.Factory(
            store = MyMindStorage.localStore(appContext),
            deck = MyMindStorage.deckRotator(appContext),
            tokenStore = EncryptedTokenStore(appContext),
            gistClient = OkHttpGitHubGistClient(),
            onWallpaperRefresh = { MyMindWallpaperService.requestRefresh(appContext) },
            onSyncScheduled = { SyncWorker.schedulePeriodicSync(appContext) }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        SyncWorker.schedulePeriodicSync(applicationContext)
        viewModel.onAppOpened()

        setContent {
            MyMindTheme {
                val lifecycleOwner = LocalLifecycleOwner.current
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var route by rememberSaveable { mutableStateOf(AppRoute.MAIN) }

                DisposableEffect(lifecycleOwner) {
                    viewModel.refreshOnResume(isMyMindWallpaperActive(this@MainActivity))
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            viewModel.refreshOnResume(isMyMindWallpaperActive(this@MainActivity))
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                BackHandler(enabled = route != AppRoute.MAIN) {
                    route = when (route) {
                        AppRoute.QR_SCANNER -> AppRoute.SETTINGS
                        AppRoute.SETTINGS -> AppRoute.MAIN
                        AppRoute.MAIN -> AppRoute.MAIN
                    }
                }

                when (route) {
                    AppRoute.MAIN -> {
                        MainScreen(
                            uiState = uiState,
                            onOpenSettings = { route = AppRoute.SETTINGS },
                            onSetWallpaper = { openLiveWallpaperPicker() },
                            onNextWallpaper = { viewModel.nextWallpaper() },
                            onSyncNow = { viewModel.syncNow() },
                            onSelectCategory = { viewModel.selectCategory(it) },
                            onSearchQueryChange = { viewModel.setSearchQuery(it) },
                            onAddEntry = { text, categoryId, onSuccess ->
                                viewModel.addEntry(text, categoryId, onSuccess)
                            },
                            onAddBulk = { rawText, mode, categoryId, onComplete ->
                                viewModel.bulkAdd(rawText, mode, categoryId, onComplete)
                            },
                            onUpdateEntry = { id, text, categoryId, onSuccess ->
                                viewModel.updateEntry(id, text, categoryId, onSuccess)
                            },
                            onDeleteEntry = { viewModel.deleteEntry(it) },
                            onUndoDelete = { viewModel.undoDelete() },
                            onClearUndo = { viewModel.clearUndoCandidate() },
                            onAddCategory = { name, onSuccess ->
                                viewModel.addCategory(name, onSuccess)
                            },
                            onRenameCategory = { id, name, onSuccess ->
                                viewModel.renameCategory(id, name, onSuccess)
                            },
                            onDeleteCategory = { id, onSuccess ->
                                viewModel.deleteCategory(id, onSuccess)
                            },
                            onDismissError = { viewModel.dismissError() }
                        )
                    }

                    AppRoute.SETTINGS -> {
                        SettingsScreen(
                            uiState = uiState,
                            onBack = { route = AppRoute.MAIN },
                            onOpenQrScanner = { route = AppRoute.QR_SCANNER },
                            onConnectToken = { token, onSuccess ->
                                viewModel.connectWithToken(token, onSuccess)
                            },
                            onSyncNow = { viewModel.syncNow() },
                            onDisconnect = { viewModel.disconnectGitHub() },
                            onSetWallpaper = { openLiveWallpaperPicker() },
                            onToggleHyperOsLockFallback = { enabled ->
                                viewModel.setHyperOsLockFallbackEnabled(enabled)
                            },
                            onDismissError = { viewModel.dismissError() },
                            onReportError = { message -> viewModel.reportError(message) }
                        )
                    }

                    AppRoute.QR_SCANNER -> {
                        QrScannerScreen(
                            onBack = { route = AppRoute.SETTINGS },
                            onPayloadScanned = { rawPayload ->
                                route = AppRoute.SETTINGS
                                viewModel.pairWithQrPayload(rawPayload)
                            }
                        )
                    }
                }
            }
        }
    }

    private fun openLiveWallpaperPicker() {
        val component = ComponentName(this, MyMindWallpaperService::class.java)
        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        val chooserIntent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)

        try {
            startActivity(directIntent)
        } catch (_: ActivityNotFoundException) {
            launchFallbackChooser(chooserIntent)
        } catch (_: SecurityException) {
            launchFallbackChooser(chooserIntent)
        }
    }

    private fun launchFallbackChooser(chooserIntent: Intent) {
        try {
            startActivity(chooserIntent)
        } catch (_: Exception) {
            viewModel.reportError(
                "Could not open the Live Wallpaper picker. Choose myMind from your system Wallpaper settings."
            )
        }
    }

    companion object {
        fun isMyMindWallpaperActive(context: Context): Boolean {
            return try {
                val wallpaperInfo = WallpaperManager.getInstance(context).wallpaperInfo
                wallpaperInfo?.component == ComponentName(context, MyMindWallpaperService::class.java)
            } catch (_: Exception) {
                false
            }
        }
    }
}
