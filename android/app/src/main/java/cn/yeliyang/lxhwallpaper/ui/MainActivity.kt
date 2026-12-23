package cn.yeliyang.lxhwallpaper.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.data.ImageFetchResult
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.data.LastSyncStatus
import cn.yeliyang.lxhwallpaper.data.Manifest
import cn.yeliyang.lxhwallpaper.data.ManifestFetchResult
import cn.yeliyang.lxhwallpaper.data.ManifestParser
import cn.yeliyang.lxhwallpaper.databinding.ActivityMainBinding
import cn.yeliyang.lxhwallpaper.domain.PollScheduler
import cn.yeliyang.lxhwallpaper.domain.SyncAction
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import cn.yeliyang.lxhwallpaper.wallpaper.GallerySaver
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import cn.yeliyang.lxhwallpaper.wallpaper.WallpaperApplyResult
import coil.load
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

class MainActivity :
    AppCompatActivity(),
    OnboardingDialogFragment.Listener,
    IssueDetailBottomSheet.Listener,
    SettingsBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: LxhApp
    private lateinit var adapter: GalleryAdapter

    private var currentManifest: Manifest? = null
    private var pendingSafSourceFile: File? = null
    private var isApplyingWallpaper: Boolean = false

    private val safCreateLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/*"),
    ) { uri ->
        val src = pendingSafSourceFile
        pendingSafSourceFile = null
        if (uri == null || src == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = GallerySaver.copyToDocumentUri(this@MainActivity, src, uri)
            toast(if (ok) "原图已保存" else "保存原图失败")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        app = application as LxhApp

        adapter = GalleryAdapter { issue ->
            val sheet = IssueDetailBottomSheet()
            sheet.setIssue(issue)
            sheet.show(supportFragmentManager, IssueDetailBottomSheet.TAG)
        }
        binding.galleryRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.galleryRecycler.adapter = adapter

        binding.swipeRefresh.setOnRefreshListener {
            refreshManifest(allowForegroundAutoCatchUp = true)
        }

        binding.btnSettings.setOnClickListener {
            SettingsBottomSheet().show(supportFragmentManager, SettingsBottomSheet.TAG)
        }

        binding.btnStatusRetry.setOnClickListener {
            refreshManifest(allowForegroundAutoCatchUp = true)
        }

        binding.btnStatusOpenWeb.setOnClickListener {
            openExternalUrl(BuildConfig.SITE_URL)
        }

        binding.btnUpdateDownload.setOnClickListener {
            openExternalUrl(BuildConfig.SITE_URL)
        }

        binding.btnUpdateDismiss.setOnClickListener {
            val code = currentManifest?.appRelease?.versionCode ?: return@setOnClickListener
            lifecycleScope.launch {
                app.prefs.dismissUpdateVersion(code)
                binding.updateBanner.visibility = View.GONE
            }
        }

        binding.btnApplyLatest.setOnClickListener {
            val latest = currentManifest?.latestIssue()
            if (latest == null) {
                toast("暂无可应用的节气壁纸")
            } else {
                applyIssueManually(latest)
            }
        }

        binding.btnSaveLatestOrig.setOnClickListener {
            val latest = currentManifest?.latestIssue()
            if (latest == null) {
                toast("暂无可保存的原图")
            } else {
                saveOriginalImage(latest)
            }
        }

        lifecycleScope.launch {
            val settings = app.prefs.current()
            settings.cachedManifestJson?.let { raw ->
                runCatching { ManifestParser.parse(raw) }.getOrNull()?.let { cached ->
                    currentManifest = cached
                    renderManifest(cached)
                }
            }
            if (!settings.onboardingDone) {
                if (supportFragmentManager.findFragmentByTag(OnboardingDialogFragment.TAG) == null) {
                    OnboardingDialogFragment().show(supportFragmentManager, OnboardingDialogFragment.TAG)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        updateSettingsBadge()
        refreshManifest(allowForegroundAutoCatchUp = true)
    }

    override fun onOnboardingFinished(
        target: WallpaperTarget,
        autoUpdate: Boolean,
        applyImmediately: Boolean,
    ) {
        lifecycleScope.launch {
            val latest = currentManifest?.latestIssue()
            val anchor = if (applyImmediately) {
                null
            } else {
                SyncDecision.onOnboardingSaveOnly(latest?.asRef())
            }
            val pendingSaveOnly = !applyImmediately && anchor == null
            app.prefs.completeOnboarding(
                target = target,
                autoUpdate = autoUpdate,
                anchorLatest = anchor,
                pendingSaveOnlyAnchor = pendingSaveOnly,
            )
            updateSettingsBadge()
            rearmScheduleFromCurrentManifest()

            if (applyImmediately) {
                if (latest != null) {
                    applyIssueAsAuto(latest, target)
                } else {
                    refreshManifest(allowForegroundAutoCatchUp = true, forceApplyLatest = true)
                }
            } else {
                toast("设置已保存，将在下一期节气上线时自动生效")
            }
        }
    }

    override fun onApplyIssueRequested(issue: IssueItem) {
        applyIssueManually(issue)
    }

    override fun onSaveOriginalRequested(issue: IssueItem) {
        saveOriginalImage(issue)
    }

    override fun onSettingsChanged() {
        updateSettingsBadge()
        lifecycleScope.launch {
            rearmScheduleFromCurrentManifest()
            currentManifest?.let { renderManifest(it) }
        }
    }

    private fun updateSettingsBadge() {
        lifecycleScope.launch {
            val s = app.prefs.current()
            val profile = KeepAliveHelper.currentProfile()
            val summary = KeepAliveHelper.summarizeChecklist(
                notificationsGranted = KeepAliveHelper.isNotificationsGranted(this@MainActivity),
                batteryOptimizationIgnored = KeepAliveHelper.isBatteryOptimizationIgnored(this@MainActivity),
                requiresOemAutostart = profile.requiresOemAutostartStep,
                oemAutostartVisited = s.oemAutostartVisited,
            )
            binding.settingsDot.visibility = if (s.autoUpdate && !summary.allReady) View.VISIBLE else View.GONE
        }
    }

    private fun refreshManifest(
        allowForegroundAutoCatchUp: Boolean,
        forceApplyLatest: Boolean = false,
    ) {
        binding.swipeRefresh.isRefreshing = true
        lifecycleScope.launch {
            val res = app.manifestRepository.fetchManifest()
            binding.swipeRefresh.isRefreshing = false
            when (res) {
                is ManifestFetchResult.Success -> {
                    currentManifest = res.manifest
                    app.prefs.cacheManifest(res.rawJson)
                    binding.statusBanner.visibility = View.GONE
                    renderManifest(res.manifest)
                    rearmScheduleFromCurrentManifest()

                    if (allowForegroundAutoCatchUp) {
                        val settings = app.prefs.current()
                        val latest = res.manifest.latestIssue()
                        if (forceApplyLatest && latest != null && settings.target != null) {
                            applyIssueAsAuto(latest, settings.target)
                        } else {
                            when (
                                val decision = SyncDecision.decideBackgroundSync(
                                    state = settings.toSyncSnapshot(),
                                    manifestLatest = latest?.asRef(),
                                )
                            ) {
                                is SyncAction.AnchorOnly -> {
                                    app.prefs.anchorSaveOnly(decision.latestIssue)
                                }
                                is SyncAction.Apply -> {
                                    if (latest != null && settings.target != null) {
                                        applyIssueAsAuto(latest, settings.target)
                                    }
                                }
                                is SyncAction.Skip -> Unit
                            }
                        }
                    }
                }
                is ManifestFetchResult.Blocked -> {
                    app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, res.reason)
                    showStatusBanner("站点当前触发防护验证或限流，现有壁纸不受影响。${res.reason}")
                }
                is ManifestFetchResult.InvalidPayload -> {
                    app.prefs.setSyncStatus(LastSyncStatus.BLOCKED, res.reason)
                    showStatusBanner("清单校验未通过，已保留现有壁纸。${res.reason}")
                }
                is ManifestFetchResult.NetworkError -> {
                    app.prefs.setSyncStatus(LastSyncStatus.OFFLINE, res.reason)
                    showStatusBanner("暂时无法连接服务器，已保留现有壁纸。${res.reason}")
                }
            }
        }
    }

    private fun showStatusBanner(message: String) {
        binding.statusBannerText.text = message
        binding.statusBanner.visibility = View.VISIBLE
    }

    private fun renderManifest(manifest: Manifest) {
        if (!manifest.notice.isNullOrBlank()) {
            binding.noticeBanner.text = manifest.notice
            binding.noticeBanner.visibility = View.VISIBLE
        } else {
            binding.noticeBanner.visibility = View.GONE
        }

        lifecycleScope.launch {
            val settings = app.prefs.current()
            val rel = manifest.appRelease
            if (rel != null && rel.versionCode > BuildConfig.VERSION_CODE && rel.versionCode != settings.dismissedUpdateVersionCode) {
                binding.updateBannerText.text = "发现新版本 v${rel.versionName}：${rel.notes.ifBlank { "优化体验与兼容性" }}"
                binding.updateBanner.visibility = View.VISIBLE
            } else {
                binding.updateBanner.visibility = View.GONE
            }

            val latest = manifest.latestIssue()
            if (latest == null) {
                binding.heroTitle.text = "等待首期节气图上线"
                binding.heroMeta.text = "官方发布新节气图后将自动显示在这里"
                binding.heroSyncInfo.text = ""
                adapter.submitList(emptyList())
                return@launch
            }

            val heroUrl = "${BuildConfig.SITE_URL.trimEnd('/')}${latest.display.url}"
            binding.heroImage.load(heroUrl) { crossfade(true) }
            binding.heroTitle.text = latest.title
            binding.heroMeta.text = "${latest.date}  ·  ${latest.sourceCredit}"

            val nextStr = manifest.nextExpected?.let {
                "预计下期：${it.date} ${it.label.orEmpty()}".trim()
            } ?: "已启用自动更新"
            val autoLabel = if (settings.autoUpdate) "自动同步已开启（$nextStr）" else "自动同步已关闭"
            binding.heroSyncInfo.text = autoLabel

            adapter.submitList(manifest.issues)
        }
    }

    private fun applyIssueManually(issue: IssueItem) {
        if (isApplyingWallpaper) return
        isApplyingWallpaper = true
        lifecycleScope.launch {
            try {
                val settings = app.prefs.current()
                val target = settings.target ?: WallpaperTarget.BOTH
                val variant = if (settings.useOriginal) issue.orig else issue.display
                toast("正在准备「${issue.title}」壁纸…")

                when (val dl = app.imageFetcher.downloadVerified(variant.url, variant.sha256)) {
                    is ImageFetchResult.Success -> {
                        when (val applied = app.wallpaperApplier.apply(dl.file, issue.subjectBox, target)) {
                            WallpaperApplyResult.Success -> {
                                val update = SyncDecision.onManualApply(
                                    selected = issue.asRef(),
                                    currentManifestLatest = currentManifest?.latestIssue()?.asRef(),
                                )
                                app.prefs.recordManualApply(update.applied, update.lastAutoHandled)
                                toast("已将「${issue.title}」设为壁纸")
                            }
                            is WallpaperApplyResult.Failed -> {
                                toast("设置壁纸失败：${applied.reason}")
                            }
                        }
                    }
                    else -> toast("图片下载或校验失败，已保留当前壁纸")
                }
            } finally {
                isApplyingWallpaper = false
            }
        }
    }

    private fun applyIssueAsAuto(issue: IssueItem, target: WallpaperTarget) {
        if (isApplyingWallpaper) return
        isApplyingWallpaper = true
        lifecycleScope.launch {
            try {
                val settings = app.prefs.current()
                val variant = if (settings.useOriginal) issue.orig else issue.display
                when (val dl = app.imageFetcher.downloadVerified(variant.url, variant.sha256)) {
                    is ImageFetchResult.Success -> {
                        when (val applied = app.wallpaperApplier.apply(dl.file, issue.subjectBox, target)) {
                            WallpaperApplyResult.Success -> {
                                app.prefs.recordAutoApply(issue.asRef())
                                toast("已自动换上最新节气「${issue.title}」")
                            }
                            is WallpaperApplyResult.Failed -> {
                                app.prefs.setSyncStatus(LastSyncStatus.APPLY_FAILED, applied.reason)
                                toast("自动设置壁纸受限：${applied.reason}")
                            }
                        }
                    }
                    else -> {
                        app.prefs.setSyncStatus(LastSyncStatus.APPLY_FAILED, "壁纸下载校验未通过")
                        toast("壁纸下载校验未通过，已保留当前壁纸")
                    }
                }
            } finally {
                isApplyingWallpaper = false
            }
        }
    }

    private fun saveOriginalImage(issue: IssueItem) {
        lifecycleScope.launch {
            toast("正在下载「${issue.title}」官方原图…")
            when (val dl = app.imageFetcher.downloadVerified(issue.orig.url, issue.orig.sha256)) {
                is ImageFetchResult.Success -> {
                    val ext = issue.orig.url.substringAfterLast('.', "jpg")
                    val filename = "${issue.id}.$ext"
                    if (GallerySaver.supportsDirectMediaStoreSave()) {
                        val saved = GallerySaver.saveToMediaStore(
                            context = this@MainActivity,
                            sourceFile = dl.file,
                            displayName = filename,
                            mimeType = issue.orig.mime,
                        )
                        toast(if (saved) "官方原图已保存到相册" else "保存原图失败")
                    } else {
                        pendingSafSourceFile = dl.file
                        safCreateLauncher.launch(filename)
                    }
                }
                else -> toast("原图下载或校验失败")
            }
        }
    }

    private suspend fun rearmScheduleFromCurrentManifest() {
        val settings = app.prefs.current()
        if (!settings.onboardingDone || !settings.autoUpdate) {
            app.syncTrigger.cancelAll()
            return
        }
        val manifest = currentManifest
        if (manifest == null) {
            app.syncTrigger.scheduleNext(15L, settings.wifiOnly)
            return
        }
        val jitter = app.prefs.ensureJitterSeed()
        val delayMin = PollScheduler.computeNextDelayMinutes(
            now = Instant.now(),
            nextExpected = manifest.nextExpected,
            latestIssueDate = manifest.latestIssue()?.date,
            poll = manifest.poll,
            jitterFraction = jitter,
        )
        app.syncTrigger.scheduleNext(delayMin, settings.wifiOnly)
    }

    private fun openExternalUrl(url: String) {
        if (!url.startsWith("https://")) return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            toast("未找到可用的浏览器应用")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
