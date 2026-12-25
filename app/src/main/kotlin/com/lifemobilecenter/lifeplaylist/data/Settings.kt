package com.lifemobilecenter.lifeplaylist.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lifemobilecenter.lifeplaylist.BuildConfig
import com.lifemobilecenter.lifeplaylist.core.QualityChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ThemeMode(val label: String) { SYSTEM("Same as phone"), DARK("Dark"), LIGHT("Light") }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val wifiOnly: Boolean = true,
    val parallel: Int = 2,
    val quality: QualityChoice = QualityChoice.P720,
    /** The folder the person chose, or null for the phone's Movies and Music folders. */
    val folderUri: String? = null,
    val organize: Boolean = true,
    val notifyDone: Boolean = true,
    val saveHistory: Boolean = true,
    val hideInRecents: Boolean = false,
    val hasOwnApiKey: Boolean = false,
)

private val Context.store by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val parallel = intPreferencesKey("parallel")
        val quality = stringPreferencesKey("quality")
        val folder = stringPreferencesKey("folder")
        val organize = booleanPreferencesKey("organize")
        val notifyDone = booleanPreferencesKey("notify_done")
        val saveHistory = booleanPreferencesKey("save_history")
        val hideInRecents = booleanPreferencesKey("hide_in_recents")
        val apiKey = stringPreferencesKey("api_key")
    }

    val settings: Flow<AppSettings> = context.store.data.map(::read).distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = ThemeMode.entries.firstOrNull { it.name == p[Keys.theme] } ?: d.theme,
            wifiOnly = p[Keys.wifiOnly] ?: d.wifiOnly,
            parallel = (p[Keys.parallel] ?: d.parallel).coerceIn(1, 5),
            quality = QualityChoice.entries.firstOrNull { it.name == p[Keys.quality] } ?: d.quality,
            folderUri = p[Keys.folder],
            organize = p[Keys.organize] ?: d.organize,
            notifyDone = p[Keys.notifyDone] ?: d.notifyDone,
            saveHistory = p[Keys.saveHistory] ?: d.saveHistory,
            hideInRecents = p[Keys.hideInRecents] ?: d.hideInRecents,
            hasOwnApiKey = p[Keys.apiKey] != null,
        )
    }

    suspend fun setTheme(v: ThemeMode) = put(Keys.theme, v.name)
    suspend fun setWifiOnly(v: Boolean) = put(Keys.wifiOnly, v)
    suspend fun setParallel(v: Int) = put(Keys.parallel, v.coerceIn(1, 5))
    suspend fun setQuality(v: QualityChoice) = put(Keys.quality, v.name)
    suspend fun setFolder(v: String?) = put(Keys.folder, v)
    suspend fun setOrganize(v: Boolean) = put(Keys.organize, v)
    suspend fun setNotifyDone(v: Boolean) = put(Keys.notifyDone, v)
    suspend fun setSaveHistory(v: Boolean) = put(Keys.saveHistory, v)
    suspend fun setHideInRecents(v: Boolean) = put(Keys.hideInRecents, v)

    suspend fun setApiKey(key: String?) {
        val saved = key?.trim()?.takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.IO) { SecretBox.encrypt(it) } }
        put(Keys.apiKey, saved)
    }

    /** The person's own key if they saved one, otherwise the key built into the app. */
    suspend fun apiKey(): String? = withContext(Dispatchers.IO) {
        context.store.data.first()[Keys.apiKey]?.let(SecretBox::decrypt)
            ?: BuildConfig.YOUTUBE_API_KEY.takeIf { it.isNotBlank() }
    }

    private suspend fun <T> put(key: Preferences.Key<T>, value: T?) {
        context.store.edit { if (value == null) it.remove(key) else it[key] = value }
    }
}

/** Encrypts small secrets with a key held in the Android Keystore. */
private object SecretBox {
    private const val ALIAS = "life_playlist_secrets"
    private const val MODE = "AES/GCM/NoPadding"

    fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(text: String): String? = runCatching {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(spec); generateKey() }
    }
}
