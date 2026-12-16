package com.photocast.tv.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.photocast.tv.data.db.PlayMode
import com.photocast.tv.data.db.PlayerCorner
import com.photocast.tv.data.db.PlayerSize
import com.photocast.tv.data.db.ScaleMode
import com.photocast.tv.data.db.TransitionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "photocast_settings")

data class AppSettings(
    val playMode: PlayMode = PlayMode.RANDOM_MIX,
    val transitionType: TransitionType = TransitionType.SLOW_ZOOM,
    val slideDurationSeconds: Int = 10,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val ambientBlurredBackdrop: Boolean = true,
    val showClockOverlay: Boolean = true,
    val showFilenameOverlay: Boolean = false,
    val showMusicOverlay: Boolean = true,
    val rescanOnStartup: Boolean = false,
    val autoStartOnBoot: Boolean = false,
    val playerCorner: PlayerCorner = PlayerCorner.BOTTOM_RIGHT,
    val playerSize: PlayerSize = PlayerSize.SMALL,
    val playerVisible: Boolean = true,
    val playerOpacityPercent: Int = 88,
    val nightDimEnabled: Boolean = false,
    val nightDimStartHour: Int = 22,
    val nightDimEndHour: Int = 6,
    val nightDimStrengthPercent: Int = 45,
    val sleepTimerMinutes: Int = 0,
    val lastMusicId: Long = -1L,
    val githubRepoSlug: String = "shujach/photocast-tv",
    val minPhotoSizeKb: Int = 40
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PLAY_MODE = stringPreferencesKey("play_mode")
        val TRANSITION_TYPE = stringPreferencesKey("transition_type")
        val SLIDE_DURATION_SEC = intPreferencesKey("slide_duration_sec")
        val SCALE_MODE = stringPreferencesKey("scale_mode")
        val AMBIENT_BLUR = booleanPreferencesKey("ambient_blur")
        val SHOW_CLOCK = booleanPreferencesKey("show_clock")
        val SHOW_FILENAME = booleanPreferencesKey("show_filename")
        val SHOW_MUSIC_BADGE = booleanPreferencesKey("show_music_badge")
        val RESCAN_ON_STARTUP = booleanPreferencesKey("rescan_on_startup")
        val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
        val PLAYER_CORNER = stringPreferencesKey("player_corner")
        val PLAYER_SIZE = stringPreferencesKey("player_size")
        val PLAYER_VISIBLE = booleanPreferencesKey("player_visible")
        val PLAYER_OPACITY = intPreferencesKey("player_opacity")
        val NIGHT_DIM_ENABLED = booleanPreferencesKey("night_dim_enabled")
        val NIGHT_DIM_START = intPreferencesKey("night_dim_start")
        val NIGHT_DIM_END = intPreferencesKey("night_dim_end")
        val NIGHT_DIM_STRENGTH = intPreferencesKey("night_dim_strength")
        val SLEEP_TIMER_MINUTES = intPreferencesKey("sleep_timer_minutes")
        val LAST_MUSIC_ID = longPreferencesKey("last_music_id")
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val MIN_PHOTO_SIZE_KB = intPreferencesKey("min_photo_size_kb")
    }

    private val encryptedPrefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "photocast_secrets",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            // Fallback only if Keystore is unavailable on an unusual TV firmware.
            context.getSharedPreferences("photocast_secrets_fallback", Context.MODE_PRIVATE)
        }
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            playMode = prefs[Keys.PLAY_MODE]?.let { runCatching { PlayMode.valueOf(it) }.getOrNull() }
                ?: PlayMode.RANDOM_MIX,
            transitionType = prefs[Keys.TRANSITION_TYPE]?.let { runCatching { TransitionType.valueOf(it) }.getOrNull() }
                ?: TransitionType.SLOW_ZOOM,
            slideDurationSeconds = prefs[Keys.SLIDE_DURATION_SEC] ?: 10,
            scaleMode = prefs[Keys.SCALE_MODE]?.let { runCatching { ScaleMode.valueOf(it) }.getOrNull() }
                ?: ScaleMode.FIT,
            ambientBlurredBackdrop = prefs[Keys.AMBIENT_BLUR] ?: true,
            showClockOverlay = prefs[Keys.SHOW_CLOCK] ?: true,
            showFilenameOverlay = prefs[Keys.SHOW_FILENAME] ?: false,
            showMusicOverlay = prefs[Keys.SHOW_MUSIC_BADGE] ?: true,
            rescanOnStartup = prefs[Keys.RESCAN_ON_STARTUP] ?: false,
            autoStartOnBoot = prefs[Keys.AUTO_START_ON_BOOT] ?: false,
            playerCorner = prefs[Keys.PLAYER_CORNER]?.let { runCatching { PlayerCorner.valueOf(it) }.getOrNull() }
                ?: PlayerCorner.BOTTOM_RIGHT,
            playerSize = prefs[Keys.PLAYER_SIZE]?.let { runCatching { PlayerSize.valueOf(it) }.getOrNull() }
                ?: PlayerSize.SMALL,
            playerVisible = prefs[Keys.PLAYER_VISIBLE] ?: true,
            playerOpacityPercent = prefs[Keys.PLAYER_OPACITY] ?: 88,
            nightDimEnabled = prefs[Keys.NIGHT_DIM_ENABLED] ?: false,
            nightDimStartHour = prefs[Keys.NIGHT_DIM_START] ?: 22,
            nightDimEndHour = prefs[Keys.NIGHT_DIM_END] ?: 6,
            nightDimStrengthPercent = prefs[Keys.NIGHT_DIM_STRENGTH] ?: 45,
            sleepTimerMinutes = prefs[Keys.SLEEP_TIMER_MINUTES] ?: 0,
            lastMusicId = prefs[Keys.LAST_MUSIC_ID] ?: -1L,
            githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG]?.ifBlank { "shujach/photocast-tv" }
                ?: "shujach/photocast-tv",
            minPhotoSizeKb = prefs[Keys.MIN_PHOTO_SIZE_KB] ?: 40
        )
    }

    suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    suspend fun setPlayMode(mode: PlayMode) = update { it[Keys.PLAY_MODE] = mode.name }
    suspend fun setTransitionType(type: TransitionType) = update { it[Keys.TRANSITION_TYPE] = type.name }
    suspend fun setSlideDuration(seconds: Int) = update { it[Keys.SLIDE_DURATION_SEC] = seconds }
    suspend fun setScaleMode(mode: ScaleMode) = update { it[Keys.SCALE_MODE] = mode.name }
    suspend fun setAmbientBlur(enabled: Boolean) = update { it[Keys.AMBIENT_BLUR] = enabled }
    suspend fun setShowClock(enabled: Boolean) = update { it[Keys.SHOW_CLOCK] = enabled }
    suspend fun setShowFilename(enabled: Boolean) = update { it[Keys.SHOW_FILENAME] = enabled }
    suspend fun setShowMusicOverlay(enabled: Boolean) = update { it[Keys.SHOW_MUSIC_BADGE] = enabled }
    suspend fun setRescanOnStartup(enabled: Boolean) = update { it[Keys.RESCAN_ON_STARTUP] = enabled }
    suspend fun setAutoStartOnBoot(enabled: Boolean) = update { it[Keys.AUTO_START_ON_BOOT] = enabled }
    suspend fun setPlayerCorner(corner: PlayerCorner) = update { it[Keys.PLAYER_CORNER] = corner.name }
    suspend fun setPlayerSize(size: PlayerSize) = update { it[Keys.PLAYER_SIZE] = size.name }
    suspend fun setPlayerVisible(visible: Boolean) = update { it[Keys.PLAYER_VISIBLE] = visible }
    suspend fun setPlayerOpacity(percent: Int) = update { it[Keys.PLAYER_OPACITY] = percent }
    suspend fun setNightDimEnabled(enabled: Boolean) = update { it[Keys.NIGHT_DIM_ENABLED] = enabled }
    suspend fun setNightDimHours(startHour: Int, endHour: Int) = update {
        it[Keys.NIGHT_DIM_START] = startHour
        it[Keys.NIGHT_DIM_END] = endHour
    }
    suspend fun setNightDimStrength(percent: Int) = update { it[Keys.NIGHT_DIM_STRENGTH] = percent }
    suspend fun setSleepTimerMinutes(minutes: Int) = update { it[Keys.SLEEP_TIMER_MINUTES] = minutes }
    suspend fun setLastMusicId(id: Long) = update { it[Keys.LAST_MUSIC_ID] = id }
    suspend fun setGithubRepoSlug(slug: String) = update { it[Keys.GITHUB_REPO_SLUG] = slug.trim() }
    suspend fun setMinPhotoSizeKb(kb: Int) = update { it[Keys.MIN_PHOTO_SIZE_KB] = kb.coerceAtLeast(0) }

    fun saveSmbPassword(sourceId: Long, password: String) {
        encryptedPrefs.edit().putString("smb_pw_$sourceId", password).apply()
    }

    fun getSmbPassword(sourceId: Long): String {
        return encryptedPrefs.getString("smb_pw_$sourceId", "") ?: ""
    }

    fun deleteSmbPassword(sourceId: Long) {
        encryptedPrefs.edit().remove("smb_pw_$sourceId").apply()
    }

    fun saveYouTubeApiKey(apiKey: String) {
        encryptedPrefs.edit().putString("yt_api_key", apiKey.trim()).apply()
    }

    fun getYouTubeApiKey(): String {
        return encryptedPrefs.getString("yt_api_key", "") ?: ""
    }
}
