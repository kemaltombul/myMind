@file:Suppress("DEPRECATION")

package com.mymind.app.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mymind.app.wallpaper.WallpaperFallbackPrefs
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore

data class GitHubCredentials(
    val token: String,
    val gistId: String? = null
)

interface SecretTokenStore {
    fun loadCredentials(): GitHubCredentials?
    fun saveCredentials(token: String, gistId: String?)
    fun clearCredentials()
    fun isHyperOsLockFallbackEnabled(): Boolean
    fun setHyperOsLockFallbackEnabled(enabled: Boolean)
}

class EncryptedTokenStore(context: Context) : SecretTokenStore {
    private val appContext: Context = context.applicationContext ?: context
    private val lock = Any()

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    override fun loadCredentials(): GitHubCredentials? = synchronized(lock) {
        val prefs = obtainPrefsOrNull() ?: return null
        return try {
            readCredentials(prefs)
        } catch (_: GeneralSecurityException) {
            val recovered = recoverCorruptedPrefs() ?: return null
            try {
                readCredentials(recovered)
            } catch (_: GeneralSecurityException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        } catch (_: RuntimeException) {
            val recovered = recoverCorruptedPrefs() ?: return null
            try {
                readCredentials(recovered)
            } catch (_: Exception) {
                null
            }
        }
    }

    override fun saveCredentials(token: String, gistId: String?) {
        val trimmedToken = token.trim()
        require(trimmedToken.isNotEmpty()) { "GitHub token cannot be empty." }
        val trimmedGistId = gistId?.trim()?.takeIf { it.isNotEmpty() }

        synchronized(lock) {
            val prefs = obtainPrefsOrNull()
                ?: throw IllegalStateException("Android Keystore storage is unavailable.")
            try {
                writeCredentials(prefs, trimmedToken, trimmedGistId)
            } catch (_: GeneralSecurityException) {
                val recovered = recoverCorruptedPrefs()
                    ?: throw IllegalStateException("Failed to reset corrupted secure storage.")
                writeCredentials(recovered, trimmedToken, trimmedGistId)
            }
        }
    }

    override fun clearCredentials(): Unit = synchronized(lock) {
        val prefs = obtainPrefsOrNull() ?: return
        try {
            prefs.edit(commit = true) {
                remove(KEY_GITHUB_TOKEN)
                remove(KEY_GIST_ID)
            }
        } catch (_: GeneralSecurityException) {
            recoverCorruptedPrefs()
        } catch (_: RuntimeException) {
            recoverCorruptedPrefs()
        }
    }

    override fun isHyperOsLockFallbackEnabled(): Boolean {
        return WallpaperFallbackPrefs.isEnabled(appContext)
    }

    override fun setHyperOsLockFallbackEnabled(enabled: Boolean) {
        WallpaperFallbackPrefs.setEnabled(appContext, enabled)
    }

    private fun readCredentials(prefs: SharedPreferences): GitHubCredentials? {
        val token = prefs.getString(KEY_GITHUB_TOKEN, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val gistId = prefs.getString(KEY_GIST_ID, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return GitHubCredentials(token = token, gistId = gistId)
    }

    private fun writeCredentials(
        prefs: SharedPreferences,
        token: String,
        gistId: String?
    ) {
        prefs.edit(commit = true) {
            putString(KEY_GITHUB_TOKEN, token)
            if (gistId != null) {
                putString(KEY_GIST_ID, gistId)
            } else {
                remove(KEY_GIST_ID)
            }
        }
    }

    private fun obtainPrefsOrNull(): SharedPreferences? {
        cachedPrefs?.let { return it }
        return try {
            createEncryptedPrefs().also { cachedPrefs = it }
        } catch (_: GeneralSecurityException) {
            recoverCorruptedPrefs()
        } catch (_: IOException) {
            recoverCorruptedPrefs()
        }
    }

    private fun recoverCorruptedPrefs(): SharedPreferences? {
        cachedPrefs = null
        runCatching { appContext.deleteSharedPreferences(PREFS_FILE_NAME) }
        runCatching { deleteMasterKeyAlias() }
        return try {
            createEncryptedPrefs().also { cachedPrefs = it }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            appContext,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun deleteMasterKeyAlias() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
            keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
        }
    }

    companion object {
        const val PREFS_FILE_NAME = "mymind_encrypted_prefs"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GIST_ID = "github_gist_id"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
