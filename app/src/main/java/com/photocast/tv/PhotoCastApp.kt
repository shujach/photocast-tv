package com.photocast.tv

import android.app.Application
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.photocast.tv.data.db.AppDatabase
import com.photocast.tv.data.local.LocalMediaScanner
import com.photocast.tv.data.music.YouTubeAccountRepository
import com.photocast.tv.data.music.YouTubeSearchService
import com.photocast.tv.data.music.YouTubeUrlParser
import com.photocast.tv.data.prefs.SettingsRepository
import com.photocast.tv.data.server.CompanionServer
import com.photocast.tv.data.smb.SmbClientManager
import com.photocast.tv.data.smb.SmbCoilFetcher
import com.photocast.tv.data.update.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PhotoCastApp : Application(), ImageLoaderFactory {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database by lazy { AppDatabase.getInstance(this) }
    val settingsRepository by lazy { SettingsRepository(this) }
    val localMediaScanner by lazy { LocalMediaScanner(this) }
    val smbClientManager by lazy {
        SmbClientManager(database.photoSourceDao(), settingsRepository)
    }
    val companionServer by lazy { CompanionServer(this) }
    val youtubeSearchService by lazy { YouTubeSearchService() }
    val youtubeAccountRepository by lazy { YouTubeAccountRepository() }
    val updateChecker by lazy { UpdateChecker() }

    override fun onCreate() {
        super.onCreate()
        Coil.setImageLoader(this)
        appScope.launch {
            if (database.musicLinkDao().count() == 0) {
                database.musicLinkDao().insertAll(YouTubeUrlParser.starterLinks())
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(SmbCoilFetcher.Factory(this@PhotoCastApp, smbClientManager))
            }
            .allowHardware(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(512L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}
