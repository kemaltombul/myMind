package com.mymind.app.wallpaper

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.util.DisplayMetrics
import android.util.Log
import android.view.SurfaceHolder
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.mymind.app.core.MyMindStorage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object WallpaperFallbackPrefs {
    const val PREFS_NAME = "mymind_wallpaper_prefs"
    const val KEY_HYPEROS_LOCK_FALLBACK_ENABLED = "hyperos_lock_fallback_enabled"

    fun isEnabled(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        return appContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HYPEROS_LOCK_FALLBACK_ENABLED, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext ?: context
        appContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_HYPEROS_LOCK_FALLBACK_ENABLED, enabled)
            }
    }
}

class MyMindWallpaperService : WallpaperService() {

    private lateinit var renderer: WallpaperCanvasRenderer

    override fun onCreate() {
        super.onCreate()
        renderer = WallpaperCanvasRenderer(applicationContext)
    }

    override fun onCreateEngine(): Engine = MyMindEngine()

    private inner class MyMindEngine : Engine() {
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val engineMutex = Mutex()
        private val advancePolicy = WallpaperAdvancePolicy()
        private val localStore by lazy { MyMindStorage.localStore(this@MyMindWallpaperService) }
        private val deckRotator by lazy { MyMindStorage.deckRotator(this@MyMindWallpaperService) }
        private val powerManager by lazy { getSystemService(PowerManager::class.java) }

        private var surfaceReady = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var hasShownOnce = false
        private var screenOffRegistered = false
        private var internalRegistered = false

        private val screenOffReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                if (isPreview) return
                if (!advancePolicy.shouldAdvanceOnScreenOff()) return

                val pendingResult: PendingResult? = goAsync()
                engineScope.launch {
                    try {
                        renderFrame(advance = true, syncLockFallback = true)
                    } finally {
                        pendingResult?.finish()
                    }
                }
            }
        }

        private val internalActionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val advance = when (action) {
                    ACTION_NEXT_WALLPAPER -> true
                    ACTION_REFRESH_WALLPAPER -> false
                    else -> return
                }
                if (advance && isPreview) return

                val pendingResult: PendingResult? = goAsync()
                engineScope.launch {
                    try {
                        renderFrame(advance = advance, syncLockFallback = !isPreview)
                    } finally {
                        pendingResult?.finish()
                    }
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)

            val internalFilter = IntentFilter().apply {
                addAction(ACTION_REFRESH_WALLPAPER)
                addAction(ACTION_NEXT_WALLPAPER)
            }
            ContextCompat.registerReceiver(
                this@MyMindWallpaperService,
                internalActionReceiver,
                internalFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            internalRegistered = true

            if (!isPreview) {
                ContextCompat.registerReceiver(
                    this@MyMindWallpaperService,
                    screenOffReceiver,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_EXPORTED
                )
                screenOffRegistered = true
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            val bounds = holder.surfaceFrame
            if (bounds.width() > 0 && bounds.height() > 0) {
                surfaceWidth = bounds.width()
                surfaceHeight = bounds.height()
                engineScope.launch {
                    renderFrame(advance = false, syncLockFallback = false)
                }
            }
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceReady = true
            surfaceWidth = width
            surfaceHeight = height
            engineScope.launch {
                renderFrame(advance = false, syncLockFallback = false)
            }
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            engineScope.launch {
                renderFrame(advance = false, syncLockFallback = false)
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) {
                hasShownOnce = true
                return
            }
            if (isPreview || !hasShownOnce) {
                return
            }

            val isInteractive = powerManager?.isInteractive ?: true
            if (advancePolicy.shouldAdvanceOnVisibilityChange(visible = false, isInteractive = isInteractive)) {
                engineScope.launch {
                    renderFrame(advance = true, syncLockFallback = true)
                }
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            if (screenOffRegistered) {
                try {
                    unregisterReceiver(screenOffReceiver)
                } catch (_: IllegalArgumentException) {
                    // Receiver was already unregistered.
                }
                screenOffRegistered = false
            }
            if (internalRegistered) {
                try {
                    unregisterReceiver(internalActionReceiver)
                } catch (_: IllegalArgumentException) {
                    // Receiver was already unregistered.
                }
                internalRegistered = false
            }
            engineScope.cancel()
            super.onDestroy()
        }

        private suspend fun renderFrame(advance: Boolean, syncLockFallback: Boolean) {
            engineMutex.withLock {
                val entryText = withContext(Dispatchers.IO) {
                    try {
                        val entries = localStore.load().activeEntries
                        val entry = if (advance) {
                            deckRotator.advance(entries)
                        } else {
                            deckRotator.currentEntry(entries)
                        }
                        entry?.text
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to load wallpaper entry", e)
                        null
                    }
                }

                drawSurfaceFrame(entryText)

                if (syncLockFallback && !isPreview && WallpaperFallbackPrefs.isEnabled(this@MyMindWallpaperService)) {
                    updateLockScreenFallback(entryText)
                }
            }
        }

        private fun drawSurfaceFrame(entryText: String?) {
            val width = surfaceWidth
            val height = surfaceHeight
            if (!surfaceReady || width <= 0 || height <= 0) {
                return
            }

            val holder = surfaceHolder
            if (holder.surface?.isValid != true) {
                return
            }

            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Throwable) {
                null
            } ?: try {
                holder.lockCanvas()
            } catch (_: Throwable) {
                null
            } ?: return

            try {
                renderer.draw(canvas = canvas, width = width, height = height, text = entryText)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Throwable) {
                    // Surface destroyed concurrently while posting frame.
                }
            }
        }

        private suspend fun updateLockScreenFallback(entryText: String?) {
            val (width, height) = resolveFallbackDimensions()
            if (width <= 0 || height <= 0) {
                return
            }

            withContext(Dispatchers.IO) {
                val wallpaperManager = WallpaperManager.getInstance(this@MyMindWallpaperService)
                if (!wallpaperManager.isSetWallpaperAllowed) {
                    return@withContext
                }
                var bitmap: Bitmap? = null
                try {
                    bitmap = renderer.renderBitmap(width = width, height = height, text = entryText)
                    wallpaperManager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
                } catch (_: SecurityException) {
                    // HyperOS lock screen policy blocked bitmap write.
                } catch (_: IOException) {
                    // Best-effort lock screen bitmap write failed.
                } catch (_: IllegalArgumentException) {
                    // Invalid dimensions rejected by WallpaperManager.
                } finally {
                    bitmap?.recycle()
                }
            }
        }

        private fun resolveFallbackDimensions(): Pair<Int, Int> {
            if (surfaceWidth > 0 && surfaceHeight > 0) {
                return surfaceWidth to surfaceHeight
            }
            val windowManager = getSystemService(WindowManager::class.java)
            if (windowManager != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bounds = windowManager.currentWindowMetrics.bounds
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        return bounds.width() to bounds.height()
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val metrics = DisplayMetrics().also {
                        windowManager.defaultDisplay?.getRealMetrics(it)
                    }
                    if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                        return metrics.widthPixels to metrics.heightPixels
                    }
                }
            }
            val displayMetrics = resources.displayMetrics
            return displayMetrics.widthPixels to displayMetrics.heightPixels
        }
    }

    companion object {
        private const val TAG = "MyMindWallpaperService"
        const val ACTION_REFRESH_WALLPAPER = "com.mymind.app.action.REFRESH_WALLPAPER"
        const val ACTION_NEXT_WALLPAPER = "com.mymind.app.action.NEXT_WALLPAPER"

        fun requestRefresh(context: Context) {
            val appContext = context.applicationContext ?: context
            val intent = Intent(ACTION_REFRESH_WALLPAPER).setPackage(appContext.packageName)
            appContext.sendBroadcast(intent)
        }

        fun requestNext(context: Context) {
            val appContext = context.applicationContext ?: context
            val intent = Intent(ACTION_NEXT_WALLPAPER).setPackage(appContext.packageName)
            appContext.sendBroadcast(intent)
        }
    }
}
