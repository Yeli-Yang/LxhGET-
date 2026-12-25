package cn.yeliyang.lxhwallpaper.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.databinding.SheetSettingsBinding
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch

class SettingsBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onSettingsChanged()
        fun onCheckUpdateRequested()
        fun onExcludeFromRecentsChanged(enabled: Boolean)
    }

    private var _binding: SheetSettingsBinding? = null
    private val binding get() = _binding!!

    private val notifLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted && isAdded) {
            val ctx = requireContext()
            runCatching { startActivity(KeepAliveHelper.createNotificationSettingsIntent(ctx)) }
                .onFailure { runCatching { startActivity(KeepAliveHelper.createAppDetailsIntent(ctx)) } }
        }
        refreshKeepAliveStatus()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        val app = ctx.applicationContext as LxhApp
        val profile = KeepAliveHelper.currentProfile()
        val palette = (activity as? MainActivity)?.currentPalette()
            ?: ThemeEngine.buildPalette(
                ThemeEngine.DEFAULT_SEED,
                ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO),
            )

        // Unified frosted Liquid Glass sheet + Android 12+ live cross-window Gaussian blur
        LiquidGlassViewHelper.enableWindowGlassBlur(dialog?.window, blurRadiusPx = 72, dimAmount = 0.28f)
        binding.settingsSheetRoot.background = LiquidGlassViewHelper.buildSheetBackground(ctx, palette)
        binding.settingsHandle.background = LiquidGlassViewHelper.buildPillBadge(ctx, palette.surfaceBorder)
        binding.tvSettingsHeading.setTextColor(palette.ink)

        binding.cardSyncGroup.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 18f)
        binding.cardKeepAliveGroup.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 18f)
        binding.cardAboutGroup.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 18f)

        binding.tvTargetLabel.setTextColor(palette.inkSoft)
        LiquidGlassViewHelper.styleSwitch(binding.swSettingsAuto, palette)
        LiquidGlassViewHelper.styleSwitch(binding.swUseOriginal, palette)
        LiquidGlassViewHelper.styleSwitch(binding.swWifiOnly, palette)
        LiquidGlassViewHelper.styleRadio(binding.rbSettingsBoth, palette)
        LiquidGlassViewHelper.styleRadio(binding.rbSettingsLock, palette)
        LiquidGlassViewHelper.styleRadio(binding.rbSettingsHome, palette)

        binding.tvKeepAliveHeading.setTextColor(palette.ink)
        LiquidGlassViewHelper.styleSwitch(binding.swExcludeFromRecents, palette)
        binding.tvKeepAliveStatus.setTextColor(palette.inkSoft)
        binding.btnSettingsNotif.applyLiquidStyle(palette, accent = false)
        binding.btnSettingsBattery.applyLiquidStyle(palette, accent = false)
        binding.btnSettingsHibernation.applyLiquidStyle(palette, accent = false)
        binding.btnSettingsAutostart.applyLiquidStyle(palette, accent = false)

        binding.tvVersionHeading.setTextColor(palette.ink)
        binding.btnCheckUpdate.applyLiquidStyle(palette, accent = true)
        binding.tvAbout.setTextColor(palette.inkSoft)
        binding.btnSettingsSite.applyLiquidStyle(palette, accent = false)

        lifecycleScope.launch {
            val s = app.prefs.current()
            binding.swSettingsAuto.isChecked = s.autoUpdate
            binding.swUseOriginal.isChecked = s.useOriginal
            binding.swWifiOnly.isChecked = s.wifiOnly
            binding.swExcludeFromRecents.isChecked = s.excludeFromRecents
            when (s.target ?: WallpaperTarget.BOTH) {
                WallpaperTarget.BOTH -> binding.rbSettingsBoth.isChecked = true
                WallpaperTarget.LOCK -> binding.rbSettingsLock.isChecked = true
                WallpaperTarget.HOME -> binding.rbSettingsHome.isChecked = true
            }

            binding.swSettingsAuto.setOnCheckedChangeListener { _, checked ->
                lifecycleScope.launch {
                    app.prefs.setAutoUpdate(checked)
                    if (!checked) {
                        app.syncTrigger.cancelAll()
                    }
                    (activity as? Listener)?.onSettingsChanged()
                }
            }

            binding.rgSettingsTarget.setOnCheckedChangeListener { _, checkedId ->
                val target = when (checkedId) {
                    binding.rbSettingsLock.id -> WallpaperTarget.LOCK
                    binding.rbSettingsHome.id -> WallpaperTarget.HOME
                    else -> WallpaperTarget.BOTH
                }
                lifecycleScope.launch {
                    app.prefs.setTarget(target)
                    (activity as? Listener)?.onSettingsChanged()
                }
            }

            binding.swUseOriginal.setOnCheckedChangeListener { _, checked ->
                lifecycleScope.launch { app.prefs.setUseOriginal(checked) }
            }

            binding.swWifiOnly.setOnCheckedChangeListener { _, checked ->
                lifecycleScope.launch {
                    app.prefs.setWifiOnly(checked)
                    (activity as? Listener)?.onSettingsChanged()
                }
            }

            binding.swExcludeFromRecents.setOnCheckedChangeListener { _, checked ->
                lifecycleScope.launch {
                    app.prefs.setExcludeFromRecents(checked)
                    (activity as? Listener)?.onExcludeFromRecentsChanged(checked)
                }
            }
        }

        binding.btnSettingsNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                runCatching { startActivity(KeepAliveHelper.createNotificationSettingsIntent(ctx)) }
                    .onFailure { runCatching { startActivity(KeepAliveHelper.createAppDetailsIntent(ctx)) } }
            }
        }
        binding.btnSettingsBattery.setOnClickListener {
            runCatching {
                startActivity(KeepAliveHelper.createBatteryWhitelistIntent(ctx))
            }.onFailure {
                startActivity(KeepAliveHelper.createAppDetailsIntent(ctx))
            }
        }
        val showHibernation = KeepAliveHelper.shouldShowHibernationStep()
        val showAutostart = profile.requiresOemAutostartStep
        binding.rowSettingsExtraKeepAlive.visibility =
            if (showHibernation || showAutostart) View.VISIBLE else View.GONE
        binding.btnSettingsHibernation.visibility = if (showHibernation) View.VISIBLE else View.GONE
        binding.btnSettingsHibernation.setOnClickListener {
            KeepAliveHelper.launchUnusedAppRestrictionsSettings(ctx)
        }
        binding.btnSettingsAutostart.visibility = if (showAutostart) View.VISIBLE else View.GONE
        if (!showHibernation) {
            (binding.btnSettingsAutostart.layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart = 0
        }
        binding.btnSettingsAutostart.setOnClickListener {
            lifecycleScope.launch { app.prefs.markOemAutostartVisited() }
            KeepAliveHelper.launchOemAutostartSettings(ctx)
        }

        binding.btnCheckUpdate.setOnClickListener {
            (activity as? Listener)?.onCheckUpdateRequested()
            dismissAllowingStateLoss()
        }

        val certInfo = if (BuildConfig.SIGNING_CERT_SHA256.isNotBlank()) {
            "\n签名证书指纹：${BuildConfig.SIGNING_CERT_SHA256}"
        } else {
            ""
        }
        binding.tvAbout.text =
            "${BuildConfig.DISPLAY_NAME} · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})$certInfo\n\n${BuildConfig.COPYRIGHT_NOTICE}"

        binding.btnSettingsSite.setOnClickListener {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.SITE_URL)))
            }
        }

        refreshKeepAliveStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshKeepAliveStatus()
        (activity as? Listener)?.onSettingsChanged()
    }

    private fun refreshKeepAliveStatus() {
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        val profile = KeepAliveHelper.currentProfile()
        val notifOk = KeepAliveHelper.isNotificationsGranted(ctx)
        val batteryOk = KeepAliveHelper.isBatteryOptimizationIgnored(ctx)

        val parts = mutableListOf(
            "通知权限：${if (notifOk) "✓ 已开启" else "○ 未开启"}",
            "电池白名单：${if (batteryOk) "✓ 已加入" else "○ 未加入"}",
        )
        if (KeepAliveHelper.shouldShowHibernationStep()) {
            val hibernationOk = KeepAliveHelper.isAppHibernationExempt(ctx)
            parts.add("防长期休眠：${if (hibernationOk) "✓ 已关闭休眠" else "○ 未豁免（建议关闭）"}")
        }
        if (profile.requiresOemAutostartStep) {
            parts.add("${profile.vendorLabel}：${profile.guidanceText}")
        }
        binding.tvKeepAliveStatus.text = parts.joinToString("\n")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "SettingsSheet"
    }
}
