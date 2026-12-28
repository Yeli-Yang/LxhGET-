package cn.yeliyang.lxhwallpaper

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import cn.yeliyang.lxhwallpaper.data.AppPreferences
import cn.yeliyang.lxhwallpaper.data.ImageFetcher
import cn.yeliyang.lxhwallpaper.data.ManifestRepository
import cn.yeliyang.lxhwallpaper.wallpaper.AppWallpaperStatePort
import cn.yeliyang.lxhwallpaper.wallpaper.WallpaperApplier
import cn.yeliyang.lxhwallpaper.wallpaper.WallpaperCoordinator
import cn.yeliyang.lxhwallpaper.worker.WorkManagerSyncTrigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class LxhApp : Application() {

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var noCacheHttpClient: OkHttpClient
        private set
    lateinit var prefs: AppPreferences
        private set
    lateinit var manifestRepository: ManifestRepository
        private set
    lateinit var imageFetcher: ImageFetcher
        private set
    lateinit var wallpaperApplier: WallpaperApplier
        private set
    lateinit var wallpaperCoordinator: WallpaperCoordinator
        private set
    lateinit var syncTrigger: WorkManagerSyncTrigger
        private set

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val httpCacheDir = File(cacheDir, "http_cache")
        okHttpClient = OkHttpClient.Builder()
            .cache(Cache(httpCacheDir, 10L * 1024L * 1024L))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        noCacheHttpClient = okHttpClient.newBuilder()
            .cache(null)
            .build()

        prefs = AppPreferences(this)
        manifestRepository = ManifestRepository(
            client = okHttpClient,
            baseUrl = BuildConfig.SITE_URL,
            userAgent = "${BuildConfig.PROJECT_ID}/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.SDK_INT})",
        )
        imageFetcher = ImageFetcher(
            client = noCacheHttpClient,
            baseUrl = BuildConfig.SITE_URL,
            cacheDir = File(cacheDir, "verified_images"),
        )
        wallpaperApplier = WallpaperApplier(this)
        wallpaperCoordinator = WallpaperCoordinator(
            statePort = AppWallpaperStatePort(prefs, wallpaperApplier),
            imageFetcher = imageFetcher,
        )
        syncTrigger = WorkManagerSyncTrigger(this)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val isSolar = BuildConfig.CADENCE == "solar_terms"
        val channel = NotificationChannel(
            CHANNEL_UPDATES,
            if (isSolar) "新节气壁纸提醒" else "新壁纸更新提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = if (isSolar) {
                "当后台换壁纸受系统限制时，提醒您点此一键应用新节气壁纸"
            } else {
                "当后台换壁纸受系统限制时，提醒您点此一键应用新壁纸"
            }
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_UPDATES = "wallpaper_updates"
    }
}
