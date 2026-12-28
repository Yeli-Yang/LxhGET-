package cn.yeliyang.lxhwallpaper.ui

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.ImageViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.data.AppRelease
import cn.yeliyang.lxhwallpaper.data.AppReleaseFetchResult
import cn.yeliyang.lxhwallpaper.data.AppUpdater
import cn.yeliyang.lxhwallpaper.data.ArchiveYearEntry
import cn.yeliyang.lxhwallpaper.data.ImageFetchResult
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.data.LastSyncStatus
import cn.yeliyang.lxhwallpaper.data.Manifest
import cn.yeliyang.lxhwallpaper.data.ManifestFetchResult
import cn.yeliyang.lxhwallpaper.data.ManifestParser
import cn.yeliyang.lxhwallpaper.data.UpdateCheckResult
import cn.yeliyang.lxhwallpaper.data.YearArchiveFetchResult
import cn.yeliyang.lxhwallpaper.databinding.ActivityMainBinding
import cn.yeliyang.lxhwallpaper.domain.AppPalette
import cn.yeliyang.lxhwallpaper.domain.ColorScheme
import cn.yeliyang.lxhwallpaper.domain.LunarCalendar
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.PolarState
import cn.yeliyang.lxhwallpaper.domain.PollScheduler
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.SyncAction
import cn.yeliyang.lxhwallpaper.domain.SyncDecision
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import cn.yeliyang.lxhwallpaper.wallpaper.ForegroundApplyOutcome
import cn.yeliyang.lxhwallpaper.wallpaper.GallerySaver
import coil.load
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.util.Locale

class MainActivity :
    AppCompatActivity(),
    OnboardingDialogFragment.Listener,
    IssueDetailBottomSheet.Listener,
    SettingsBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: LxhApp
    private lateinit var adapter: GalleryAdapter

    private val isSolarTerms: Boolean = BuildConfig.CADENCE == "solar_terms"

    private var currentManifest: Manifest? = null
    private var selectedArchiveYear: Int? = null
    private var loadedArchiveYear: Int? = null
    private var loadedArchiveSha: String? = null
    private var activeGalleryIssues: List<IssueItem> = emptyList()
    private var yearSwitchSeq: Int = 0
    private var yearPopup: PopupWindow? = null

    private var pendingSafSourceFile: File? = null
    private var isApplyingWallpaper: Boolean = false

    private var schemeMode: SchemeMode = SchemeMode.AUTO
    private var onboardingDone: Boolean = false
    private var excludeFromRecents: Boolean = true
    private var paletteSeed: PaletteSeed = ThemeEngine.DEFAULT_SEED
    private var latestArtworkBitmap: android.graphics.Bitmap? = null
    private var activePalette: AppPalette = ThemeEngine.buildPalette(
        ThemeEngine.DEFAULT_SEED,
        ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO),
    )

    fun currentPalette(): AppPalette = activePalette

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
        WindowCompat.setDecorFitsSystemWindows(window, false)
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

        // Dynamic brand/cadence copy for Fork decoupling
        binding.brandCluster.contentDescription = "返回 ${BuildConfig.DISPLAY_NAME} 默认主界面"
        binding.heroImage.contentDescription = if (isSolarTerms) "最新节气壁纸预览" else "最新作品壁纸预览"
        binding.galleryHeading.text = if (isSolarTerms) "节气图库" else "作品图库"
        binding.yearDropdownBtn.contentDescription = if (isSolarTerms) "选择节气年份" else "选择归档年份"

        // Unified brand mark + clicking brand returns cleanly to default home state
        binding.brandCluster.setOnClickListener { resetToDefaultHome() }
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.brandCluster, pressScale = 0.96f)

        // Liquid Glass year dropdown trigger
        binding.yearDropdownBtn.setOnClickListener { showYearDropdownMenu() }
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.yearDropdownBtn, pressScale = 0.94f)

        // Rounded artwork frame + tap hero to inspect full artwork sheet
        LiquidGlassViewHelper.clipRoundedCorners(binding.heroImage, 18f)
        binding.heroImage.setOnClickListener {
            val latest = currentManifest?.latestIssue() ?: return@setOnClickListener
            openIssueDetail(latest)
        }
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.heroImage, pressScale = 0.985f)

        // Vertical 2-column Photo Library grid
        adapter = GalleryAdapter(activePalette) { issue -> openIssueDetail(issue) }
        binding.galleryRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.galleryRecycler.adapter = adapter

        // Icon-only Liquid Glass 3-mode theme control: A | Sun | Moon
        binding.btnSchemeAuto.setOnClickListener { selectSchemeMode(SchemeMode.AUTO, announceAuto = true) }
        binding.btnSchemeDay.setOnClickListener { selectSchemeMode(SchemeMode.DAY, announceAuto = false) }
        binding.btnSchemeNight.setOnClickListener { selectSchemeMode(SchemeMode.NIGHT, announceAuto = false) }
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.btnSchemeAuto, pressScale = 0.92f)
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.btnSchemeDay, pressScale = 0.92f)
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.btnSchemeNight, pressScale = 0.92f)

        binding.swipeRefresh.setOnRefreshListener {
            refreshManifest(allowForegroundAutoCatchUp = true, forceNetwork = true)
        }

        binding.btnSettings.setOnClickListener {
            SettingsBottomSheet().show(supportFragmentManager, SettingsBottomSheet.TAG)
        }
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.btnSettings, pressScale = 0.92f)

        binding.btnStatusRetry.setOnClickListener {
            refreshManifest(allowForegroundAutoCatchUp = true, forceNetwork = true)
        }

        binding.btnStatusOpenWeb.setOnClickListener {
            openExternalUrl(BuildConfig.SITE_URL)
        }

        binding.btnUpdateDownload.setOnClickListener {
            val rel = currentManifest?.appRelease ?: return@setOnClickListener
            when (val check = AppUpdater.checkUpdate(rel, BuildConfig.VERSION_CODE, BuildConfig.SITE_URL)) {
                is UpdateCheckResult.Available -> openBrowserForUpdate(check.downloadUrl)
                is UpdateCheckResult.IncompatibleSdk -> {
                    toast("该版本需要 Android ${check.release.minSdk}+，当前系统暂不支持")
                }
                UpdateCheckResult.UpToDate -> {
                    toast("当前已是最新版本 v${BuildConfig.VERSION_NAME}")
                }
            }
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
                toast(if (isSolarTerms) "暂无可应用的节气壁纸" else "暂无可应用的壁纸")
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

        // Apply initial Liquid Glass palette & today's lunar date (do NOT hide from recents before onboardingDone!)
        refreshTodayLunarDate()
        applyVisualTheme(animateThumb = false)

        lifecycleScope.launch {
            val settings = app.prefs.current()
            schemeMode = settings.schemeMode
            onboardingDone = settings.onboardingDone
            applyExcludeFromRecents(settings.excludeFromRecents)
            applyVisualTheme(animateThumb = false)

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
        applyExcludeFromRecents(excludeFromRecents)
        refreshTodayLunarDate()
        if (schemeMode == SchemeMode.AUTO) {
            applyVisualTheme(animateThumb = false)
        }
        refreshManifest(allowForegroundAutoCatchUp = true, forceNetwork = false)
    }

    override fun onDestroy() {
        yearPopup?.dismiss()
        yearPopup = null
        super.onDestroy()
    }

    /**
     * Clicking the brand cluster dismisses any open year dropdown, switches back to the newest
     * archive year, and smoothly scrolls back to the latest hero card.
     */
    private fun resetToDefaultHome() {
        yearPopup?.dismiss()
        yearPopup = null

        val manifest = currentManifest
        val newestYear = manifest?.archiveYears?.firstOrNull()?.year
        if (newestYear != null && selectedArchiveYear != newestYear) {
            selectArchiveYear(newestYear)
        }

        binding.mainScrollView.smoothScrollTo(0, 0)
    }

    private fun refreshTodayLunarDate() {
        if (!isSolarTerms) {
            binding.topLunarDate.visibility = View.GONE
            return
        }
        val lunar = LunarCalendar.formatTodayLunarCst()
        if (lunar.isNotBlank()) {
            binding.topLunarDate.text = "今日 · $lunar"
            binding.topLunarDate.visibility = View.VISIBLE
        } else {
            binding.topLunarDate.visibility = View.GONE
        }
    }

    private fun selectSchemeMode(mode: SchemeMode, announceAuto: Boolean) {
        schemeMode = mode
        applyVisualTheme(animateThumb = true)
        lifecycleScope.launch {
            app.prefs.setSchemeMode(mode)
        }
        if (announceAuto) {
            val sun = ThemeEngine.currentLocalSunTimes()
            val msg = when (sun.polarState) {
                PolarState.POLAR_DAY -> "自动 · ${sun.location.label}极昼（日间）"
                PolarState.POLAR_NIGHT -> "自动 · ${sun.location.label}极夜（夜间）"
                PolarState.NORMAL -> "自动 · ${sun.location.label}日出 ${sun.sunriseText} / 日落 ${sun.sunsetText}"
            }
            toast(msg)
        }
    }

    private fun applyVisualTheme(animateThumb: Boolean) {
        val resolvedScheme = ThemeEngine.resolveSchemeForMode(schemeMode)
        val palette = ThemeEngine.buildPalette(paletteSeed, resolvedScheme)
        activePalette = palette

        val isLight = palette.scheme == ColorScheme.DAY
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = isLight
        insetsController.isAppearanceLightNavigationBars = isLight

        binding.ambientBackdrop.background = LiquidGlassViewHelper.buildAmbientBackdrop(palette)
        latestArtworkBitmap?.let { bmp ->
            LiquidGlassViewHelper.applyArtworkGaussianWash(binding.ambientArtWash, bmp, palette.scheme)
        }
        binding.swipeRefresh.setColorSchemeColors(palette.accent)
        binding.swipeRefresh.setProgressBackgroundColorSchemeColor(palette.surfaceStrong)

        binding.topBrandIcon.background = LiquidGlassViewHelper.buildGlassSurface(
            this,
            palette,
            cornerRadiusDp = 9f,
            customBg = palette.accent,
            customBorder = palette.surfaceBorder,
        )
        ImageViewCompat.setImageTintList(binding.topBrandIcon, ColorStateList.valueOf(palette.accentFg))
        binding.topTitle.setTextColor(palette.ink)
        binding.topLunarDate.setTextColor(palette.inkSoft)
        binding.schemeControl.background = LiquidGlassViewHelper.buildSegmentedTrack(this, palette)
        binding.schemeThumb.background = LiquidGlassViewHelper.buildSegmentedThumb(this, palette)

        val measuredStep = if (binding.btnSchemeDay.left > 0) {
            binding.btnSchemeDay.left.toFloat()
        } else {
            LiquidGlassViewHelper.dp(this, 30.6f)
        }
        val targetIndex = when (schemeMode) {
            SchemeMode.AUTO -> 0
            SchemeMode.DAY -> 1
            SchemeMode.NIGHT -> 2
        }
        val targetX = targetIndex * measuredStep
        if (animateThumb && ValueAnimator.areAnimatorsEnabled()) {
            binding.schemeThumb.animate()
                .translationX(targetX)
                .setDuration(260L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        } else {
            binding.schemeThumb.translationX = targetX
        }

        binding.btnSchemeAuto.isSelected = schemeMode == SchemeMode.AUTO
        binding.btnSchemeDay.isSelected = schemeMode == SchemeMode.DAY
        binding.btnSchemeNight.isSelected = schemeMode == SchemeMode.NIGHT

        binding.btnSchemeAuto.setTextColor(if (schemeMode == SchemeMode.AUTO) palette.ink else palette.inkSoft)
        ImageViewCompat.setImageTintList(
            binding.btnSchemeDay,
            ColorStateList.valueOf(if (schemeMode == SchemeMode.DAY) palette.ink else palette.inkSoft),
        )
        ImageViewCompat.setImageTintList(
            binding.btnSchemeNight,
            ColorStateList.valueOf(if (schemeMode == SchemeMode.NIGHT) palette.ink else palette.inkSoft),
        )

        binding.btnSettings.background = LiquidGlassViewHelper.buildLiquidGlassIconDrawable(
            this,
            palette,
            cornerRadiusDp = 999f,
        )
        ImageViewCompat.setImageTintList(binding.btnSettings, ColorStateList.valueOf(palette.ink))

        binding.noticeBanner.background = LiquidGlassViewHelper.buildGlassSurface(
            this,
            palette,
            cornerRadiusDp = 18f,
            strong = true,
        )
        binding.noticeBanner.setTextColor(palette.ink)

        binding.updateBanner.background = LiquidGlassViewHelper.buildGlassSurface(
            this,
            palette,
            cornerRadiusDp = 20f,
            strong = true,
        )
        binding.updateBannerText.setTextColor(palette.ink)
        binding.btnUpdateDownload.applyLiquidStyle(palette, accent = true)
        binding.btnUpdateDismiss.setTextColor(palette.inkSoft)

        binding.statusBanner.background = LiquidGlassViewHelper.buildGlassSurface(
            this,
            palette,
            cornerRadiusDp = 20f,
            customBg = palette.warnBg,
            customBorder = palette.surfaceBorder,
        )
        binding.statusBannerText.setTextColor(palette.warnInk)
        binding.btnStatusRetry.applyLiquidStyle(palette, accent = false)
        binding.btnStatusOpenWeb.setTextColor(palette.warnInk)

        binding.heroContainer.background = LiquidGlassViewHelper.buildGlassSurface(
            this,
            palette,
            cornerRadiusDp = 24f,
        )
        binding.heroImage.setBackgroundColor(palette.bg)
        binding.heroTitle.setTextColor(palette.ink)
        binding.heroLatestBadge.background = LiquidGlassViewHelper.buildPillBadge(this, palette.accentSoft)
        binding.heroLatestBadge.setTextColor(palette.accent)
        binding.heroMeta.setTextColor(palette.inkSoft)
        binding.heroSyncInfo.background = LiquidGlassViewHelper.buildPillBadge(
            this,
            palette.accentSoft,
            palette.surfaceBorder,
        )
        binding.heroSyncInfo.setTextColor(palette.accent)
        binding.btnApplyLatest.applyLiquidStyle(palette, accent = true)
        binding.btnSaveLatestOrig.applyLiquidStyle(palette, accent = false)

        binding.galleryHeading.setTextColor(palette.ink)
        binding.galleryCount.background = LiquidGlassViewHelper.buildPillBadge(
            this,
            palette.surface,
            palette.surfaceBorder,
        )
        binding.galleryCount.setTextColor(palette.inkSoft)
        binding.yearDropdownBtn.background = LiquidGlassViewHelper.buildLiquidGlassIconDrawable(
            this,
            palette,
            cornerRadiusDp = 999f,
        )
        binding.yearDropdownLabel.setTextColor(palette.ink)
        ImageViewCompat.setImageTintList(binding.yearDropdownChevron, ColorStateList.valueOf(palette.inkSoft))
        renderYearDropdownTrigger(currentManifest?.archiveYears.orEmpty())
        adapter.updateStyle(palette, currentManifest?.latestIssue()?.id)
    }

    private fun renderYearDropdownTrigger(archiveYears: List<ArchiveYearEntry>) {
        if (archiveYears.size < 2) {
            binding.yearDropdownBtn.visibility = View.GONE
            yearPopup?.dismiss()
            yearPopup = null
            return
        }
        binding.yearDropdownBtn.visibility = View.VISIBLE
        val yr = selectedArchiveYear ?: archiveYears.first().year
        val matched = archiveYears.firstOrNull { it.year == yr } ?: archiveYears.first()
        binding.yearDropdownLabel.text = "${matched.label} 年"
    }

    private fun showYearDropdownMenu() {
        val archiveYears = currentManifest?.archiveYears.orEmpty()
        if (archiveYears.size < 2) return

        val existing = yearPopup
        if (existing != null && existing.isShowing) {
            existing.dismiss()
            return
        }

        val palette = activePalette
        val padOuter = LiquidGlassViewHelper.dpInt(this, 6f)
        val itemPadH = LiquidGlassViewHelper.dpInt(this, 12f)
        val itemPadV = LiquidGlassViewHelper.dpInt(this, 10f)
        val popupWidth = LiquidGlassViewHelper.dpInt(this, 184f)
        val maxHeightPx = LiquidGlassViewHelper.dpInt(this, 300f)

        val listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padOuter, padOuter, padOuter, padOuter)
        }

        val activeYear = selectedArchiveYear ?: archiveYears.first().year
        fun addOption(primaryText: String, metaText: String, year: Int) {
            val selected = activeYear == year
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(itemPadH, itemPadV, itemPadH, itemPadV)
                background = LiquidGlassViewHelper.buildYearPillDrawable(this@MainActivity, palette, selected)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = LiquidGlassViewHelper.dpInt(this@MainActivity, 2f)
                }
                setOnClickListener {
                    yearPopup?.dismiss()
                    selectArchiveYear(year)
                }
            }

            val labelTv = TextView(this).apply {
                text = primaryText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(palette.ink)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val metaTv = TextView(this).apply {
                text = metaText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(if (selected) palette.accent else palette.inkSoft)
            }
            row.addView(labelTv)
            row.addView(metaTv)
            LiquidGlassViewHelper.attachLiquidPressFeedback(row, pressScale = 0.97f)
            listCol.addView(row)
        }

        for (entry in archiveYears) {
            addOption("${entry.label} 年", "${entry.count} 期", entry.year)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(listCol)
        }

        val glassFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = LiquidGlassViewHelper.buildGlassSurface(
                this@MainActivity,
                palette,
                cornerRadiusDp = 18f,
                strong = true,
            )
            elevation = LiquidGlassViewHelper.dp(this@MainActivity, 12f)
            addView(
                scroll,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val widthSpec = View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
        glassFrame.measure(widthSpec, heightSpec)
        val popupHeight = glassFrame.measuredHeight.coerceAtMost(maxHeightPx)

        val animEnabled = ValueAnimator.areAnimatorsEnabled()
        val popup = PopupWindow(glassFrame, popupWidth, popupHeight, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = LiquidGlassViewHelper.dp(this@MainActivity, 12f)
            setOnDismissListener {
                if (animEnabled) {
                    binding.yearDropdownChevron.animate().rotation(0f).setDuration(180L).start()
                } else {
                    binding.yearDropdownChevron.rotation = 0f
                }
                if (yearPopup === this) yearPopup = null
            }
        }
        yearPopup = popup
        if (animEnabled) {
            binding.yearDropdownChevron.animate().rotation(180f).setDuration(180L).start()
        } else {
            binding.yearDropdownChevron.rotation = 180f
        }

        val xOff = binding.yearDropdownBtn.width - popupWidth
        val yOff = LiquidGlassViewHelper.dpInt(this, 6f)
        popup.showAsDropDown(binding.yearDropdownBtn, xOff, yOff)
    }

    private fun selectArchiveYear(year: Int) {
        val manifest = currentManifest ?: return
        val entry = manifest.archiveYears.firstOrNull { it.year == year } ?: return
        if (year == selectedArchiveYear && loadedArchiveYear == year && loadedArchiveSha == entry.sha256) return

        val prevYear = selectedArchiveYear
        selectedArchiveYear = year
        renderYearDropdownTrigger(manifest.archiveYears)
        loadArchiveYear(entry, manifest.latestIssue()?.id, fallbackYear = prevYear, silent = false)
    }

    private fun loadArchiveYear(
        entry: ArchiveYearEntry,
        latestIssueId: String?,
        fallbackYear: Int?,
        silent: Boolean,
    ) {
        val reqSeq = ++yearSwitchSeq
        lifecycleScope.launch {
            when (val res = app.manifestRepository.fetchYearArchive(entry)) {
                is YearArchiveFetchResult.Success -> {
                    if (reqSeq != yearSwitchSeq) return@launch
                    selectedArchiveYear = entry.year
                    loadedArchiveYear = entry.year
                    loadedArchiveSha = entry.sha256
                    activeGalleryIssues = res.archive.issues
                    renderYearDropdownTrigger(currentManifest?.archiveYears.orEmpty())
                    updateGalleryDisplay(res.archive.issues, latestIssueId)
                }
                else -> {
                    if (reqSeq != yearSwitchSeq) return@launch
                    if (!silent) {
                        selectedArchiveYear = fallbackYear ?: currentManifest?.archiveYears?.firstOrNull()?.year
                        renderYearDropdownTrigger(currentManifest?.archiveYears.orEmpty())
                        toast("加载 ${entry.label} 年归档失败，请稍后重试")
                    } else if (activeGalleryIssues.isEmpty()) {
                        val fallbackIssues = currentManifest?.issues.orEmpty()
                        activeGalleryIssues = fallbackIssues
                        updateGalleryDisplay(fallbackIssues, latestIssueId)
                    }
                }
            }
        }
    }

    private fun updateGalleryDisplay(issues: List<IssueItem>, latestId: String?) {
        binding.galleryCount.text = "共 ${issues.size} 期"
        binding.galleryCount.visibility = if (issues.isNotEmpty()) View.VISIBLE else View.GONE
        adapter.updateStyle(activePalette, latestId)
        adapter.submitList(issues)
    }

    private fun showUpdateDialog(release: AppRelease, downloadUrl: String) {
        val sizeMb = String.format(Locale.US, "%.2f MB", release.sizeBytes / (1024.0 * 1024.0))
        val notes = release.notes.ifBlank { "优化体验与兼容性" }
        val message = buildString {
            append("最新版本：v${release.versionName}（$sizeMb）\n\n")
            append("更新说明：\n$notes\n\n")
            append("点击「前往下载」将调用系统浏览器下载官方安装包并完成安装。")
        }
        AlertDialog.Builder(this)
            .setTitle("发现新版本")
            .setMessage(message)
            .setPositiveButton("前往下载") { _, _ ->
                openBrowserForUpdate(downloadUrl)
            }
            .setNegativeButton("稍后再说", null)
            .show()
    }

    private fun openBrowserForUpdate(downloadUrl: String) {
        val launched = runCatching {
            startActivity(AppUpdater.createBrowserDownloadIntent(downloadUrl))
        }.isSuccess
        if (launched) {
            toast("正在调用系统浏览器下载安装包…")
            return
        }

        // Fallback 1: try opening official website
        val openedSite = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.SITE_URL)))
        }.isSuccess
        if (openedSite) {
            toast("已打开官网，请在页面中下载最新安装包")
            return
        }

        // Fallback 2: copy download URL to clipboard when no browser is available
        runCatching {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("APK Download URL", downloadUrl))
        }
        toast("未找到可用浏览器，下载链接已复制到剪贴板，请手动粘贴到浏览器打开")
    }

    private fun openIssueDetail(issue: IssueItem) {
        IssueDetailBottomSheet.newInstance(issue)
            .show(supportFragmentManager, IssueDetailBottomSheet.TAG)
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
            onboardingDone = true
            applyExcludeFromRecents(app.prefs.current().excludeFromRecents)
            rearmScheduleFromCurrentManifest()

            if (applyImmediately) {
                if (latest != null) {
                    applyIssueAsAuto(latest, forceApply = true)
                } else {
                    refreshManifest(allowForegroundAutoCatchUp = true, forceNetwork = true, forceApplyLatest = true)
                }
            } else {
                toast(
                    if (isSolarTerms) {
                        "设置已保存，将在下一期节气上线时自动生效"
                    } else {
                        "设置已保存，将在下一期作品上线时自动生效"
                    },
                )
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
        lifecycleScope.launch {
            rearmScheduleFromCurrentManifest()
            currentManifest?.let { renderManifest(it) }
        }
    }

    override fun onExcludeFromRecentsChanged(enabled: Boolean) {
        applyExcludeFromRecents(enabled)
    }

    private fun applyExcludeFromRecents(exclude: Boolean) {
        excludeFromRecents = exclude
        // Never hide from Recents before onboarding completes so users returning from system settings
        // (notification/battery/autostart) can still switch back via the Recents switcher.
        val effectiveExclude = exclude && onboardingDone
        runCatching {
            val am = getSystemService(ActivityManager::class.java) ?: return
            am.appTasks.forEach { task -> task.setExcludeFromRecents(effectiveExclude) }
        }
    }

    override fun onCheckUpdateRequested() {
        toast("正在检查最新版本…")
        lifecycleScope.launch {
            val (manifestRes, releaseRes) = coroutineScope {
                val manifestJob = async { app.manifestRepository.fetchManifest(forceNetwork = true) }
                val releaseJob = async { app.manifestRepository.fetchAppRelease(forceNetwork = true) }
                manifestJob.await() to releaseJob.await()
            }
            val effectiveRelease: AppRelease?
            var checkSucceeded = false

            if (manifestRes is ManifestFetchResult.Success) {
                effectiveRelease = when (releaseRes) {
                    is AppReleaseFetchResult.Success -> releaseRes.release
                    AppReleaseFetchResult.NotFound,
                    AppReleaseFetchResult.Unavailable,
                    -> manifestRes.manifest.appRelease
                }
                val merged = manifestRes.manifest.copy(appRelease = effectiveRelease)
                currentManifest = merged
                app.prefs.cacheManifest(manifestRes.rawJson)
                renderManifest(merged)
                checkSucceeded = true
            } else if (releaseRes is AppReleaseFetchResult.Success) {
                effectiveRelease = releaseRes.release
                currentManifest?.let { existing ->
                    val merged = existing.copy(appRelease = effectiveRelease)
                    currentManifest = merged
                    renderManifest(merged)
                }
                checkSucceeded = true
            } else {
                effectiveRelease = null
            }

            if (!checkSucceeded) {
                toast("检查更新失败，请稍后重试")
                return@launch
            }

            when (val check = AppUpdater.checkUpdate(effectiveRelease, BuildConfig.VERSION_CODE, BuildConfig.SITE_URL)) {
                is UpdateCheckResult.Available -> {
                    val rel = check.release
                    binding.updateBannerText.text =
                        "发现新版本 v${rel.versionName}：${rel.notes.ifBlank { "优化体验与兼容性" }}"
                    binding.updateBanner.visibility = View.VISIBLE
                    showUpdateDialog(rel, check.downloadUrl)
                }
                is UpdateCheckResult.IncompatibleSdk -> {
                    toast("发现 v${check.release.versionName}，但需要 Android ${check.release.minSdk}+，当前系统暂不支持")
                }
                UpdateCheckResult.UpToDate -> {
                    toast("当前已是最新版本 v${BuildConfig.VERSION_NAME}")
                }
            }
        }
    }

    private fun refreshManifest(
        allowForegroundAutoCatchUp: Boolean,
        forceNetwork: Boolean = false,
        forceApplyLatest: Boolean = false,
    ) {
        binding.swipeRefresh.isRefreshing = true
        lifecycleScope.launch {
            val (res, releaseRes) = coroutineScope {
                val manifestJob = async { app.manifestRepository.fetchManifest(forceNetwork = forceNetwork) }
                val releaseJob = async { app.manifestRepository.fetchAppRelease(forceNetwork = forceNetwork) }
                manifestJob.await() to releaseJob.await()
            }
            binding.swipeRefresh.isRefreshing = false
            when (res) {
                is ManifestFetchResult.Success -> {
                    val resolvedRelease = when (releaseRes) {
                        is AppReleaseFetchResult.Success -> releaseRes.release
                        AppReleaseFetchResult.NotFound,
                        AppReleaseFetchResult.Unavailable,
                        -> res.manifest.appRelease
                    }
                    val merged = res.manifest.copy(appRelease = resolvedRelease)
                    currentManifest = merged
                    app.prefs.cacheManifest(res.rawJson)
                    binding.statusBanner.visibility = View.GONE
                    renderManifest(merged)
                    rearmScheduleFromCurrentManifest()

                    if (allowForegroundAutoCatchUp) {
                        val settings = app.prefs.current()
                        val latest = res.manifest.latestIssue()
                        if (forceApplyLatest && latest != null && settings.target != null) {
                            applyIssueAsAuto(latest, forceApply = true)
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
                                        applyIssueAsAuto(latest, forceApply = false)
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
            val updateCheck = AppUpdater.checkUpdate(
                release = manifest.appRelease,
                currentVersionCode = BuildConfig.VERSION_CODE,
                baseUrl = BuildConfig.SITE_URL,
            )
            if (updateCheck is UpdateCheckResult.Available &&
                updateCheck.release.versionCode != settings.dismissedUpdateVersionCode
            ) {
                val rel = updateCheck.release
                binding.updateBannerText.text =
                    "发现新版本 v${rel.versionName}：${rel.notes.ifBlank { "优化体验与兼容性" }}"
                binding.updateBanner.visibility = View.VISIBLE
            } else {
                binding.updateBanner.visibility = View.GONE
            }

            val latest = manifest.latestIssue()
            if (latest == null) {
                binding.heroTitle.text = if (isSolarTerms) "等待首期节气图上线" else "等待首期作品上线"
                binding.heroLatestBadge.visibility = View.GONE
                binding.heroMeta.text = if (isSolarTerms) {
                    "官方发布新节气图后将自动显示在这里"
                } else {
                    "官方发布新作品后将自动显示在这里"
                }
                binding.heroSyncInfo.visibility = View.GONE
                binding.yearDropdownBtn.visibility = View.GONE
                binding.galleryCount.visibility = View.GONE
                adapter.submitList(emptyList())
                return@launch
            }

            // Apply build-time precomputed palette immediately before image decode finishes
            latest.palette?.let { precomputed ->
                if (precomputed != paletteSeed) {
                    paletteSeed = precomputed
                    applyVisualTheme(animateThumb = false)
                }
            }

            val heroUrl = "${BuildConfig.SITE_URL.trimEnd('/')}${latest.display.url}"
            binding.heroImage.load(heroUrl) {
                crossfade(true)
                allowHardware(false)
                listener(
                    onSuccess = { _, result ->
                        val bmp = (result.drawable as? BitmapDrawable)?.bitmap
                        if (bmp != null) {
                            latestArtworkBitmap = bmp
                            if (latest.palette == null) {
                                paletteSeed = LiquidGlassViewHelper.extractSeedFromBitmap(bmp)
                            }
                            applyVisualTheme(animateThumb = false)
                        }
                    },
                )
            }
            binding.heroTitle.text = latest.title
            binding.heroLatestBadge.visibility = View.VISIBLE
            binding.heroMeta.text = "${latest.date}  ·  ${latest.sourceCredit}"

            val nextStr = manifest.nextExpected?.let {
                "下期预计 ${it.date} ${it.label.orEmpty()}".trim()
            } ?: "已启用自动更新"
            binding.heroSyncInfo.text = if (settings.autoUpdate) "自动同步已开启 · $nextStr" else "自动同步已关闭"
            binding.heroSyncInfo.visibility = View.VISIBLE

            // Default directly to the newest archive year
            val years = manifest.archiveYears
            if (years.isEmpty()) {
                selectedArchiveYear = null
                loadedArchiveYear = null
                loadedArchiveSha = null
                activeGalleryIssues = manifest.issues
                renderYearDropdownTrigger(emptyList())
                updateGalleryDisplay(manifest.issues, latest.id)
            } else {
                val targetEntry = years.firstOrNull { it.year == selectedArchiveYear } ?: years.first()
                selectedArchiveYear = targetEntry.year
                renderYearDropdownTrigger(years)
                if (loadedArchiveYear == targetEntry.year && loadedArchiveSha == targetEntry.sha256 && activeGalleryIssues.isNotEmpty()) {
                    updateGalleryDisplay(activeGalleryIssues, latest.id)
                } else {
                    if (activeGalleryIssues.isEmpty()) {
                        updateGalleryDisplay(manifest.issues, latest.id)
                    }
                    loadArchiveYear(targetEntry, latest.id, fallbackYear = loadedArchiveYear, silent = true)
                }
            }
        }
    }

    private fun applyIssueManually(issue: IssueItem) {
        if (isApplyingWallpaper) return
        isApplyingWallpaper = true
        lifecycleScope.launch {
            try {
                toast("正在准备「${issue.title}」壁纸…")
                when (
                    val res = app.wallpaperCoordinator.applyManually(
                        issue = issue,
                        currentManifestLatest = currentManifest?.latestIssue()?.asRef(),
                    )
                ) {
                    ForegroundApplyOutcome.Applied -> toast("已将「${issue.title}」设为壁纸")
                    is ForegroundApplyOutcome.ApplyFailed -> toast("设置壁纸失败：${res.reason}")
                    is ForegroundApplyOutcome.DownloadFailed -> toast("图片下载或校验失败，已保留当前壁纸")
                    ForegroundApplyOutcome.Skipped -> Unit
                }
            } finally {
                isApplyingWallpaper = false
            }
        }
    }

    private fun applyIssueAsAuto(issue: IssueItem, forceApply: Boolean) {
        if (isApplyingWallpaper) return
        isApplyingWallpaper = true
        lifecycleScope.launch {
            try {
                when (val res = app.wallpaperCoordinator.applyForegroundAuto(issue, forceApply = forceApply)) {
                    ForegroundApplyOutcome.Applied -> {
                        toast(
                            if (isSolarTerms) {
                                "已自动换上最新节气「${issue.title}」"
                            } else {
                                "已自动换上最新壁纸「${issue.title}」"
                            },
                        )
                    }
                    is ForegroundApplyOutcome.ApplyFailed -> toast("自动设置壁纸受限：${res.reason}")
                    is ForegroundApplyOutcome.DownloadFailed -> toast("壁纸下载校验未通过，已保留当前壁纸")
                    ForegroundApplyOutcome.Skipped -> Unit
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
