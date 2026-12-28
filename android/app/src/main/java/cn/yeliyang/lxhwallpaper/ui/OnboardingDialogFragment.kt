package cn.yeliyang.lxhwallpaper.ui

import android.Manifest
import android.app.Dialog
import android.content.DialogInterface
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.databinding.DialogOnboardingBinding
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class OnboardingDialogFragment : DialogFragment() {

    interface Listener {
        fun onOnboardingFinished(
            target: WallpaperTarget,
            autoUpdate: Boolean,
            applyImmediately: Boolean,
        )
    }

    private var _binding: DialogOnboardingBinding? = null
    private val binding get() = _binding!!
    private var checklistJob: Job? = null

    private val notifLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted && isAdded) {
            val ctx = requireContext()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                runCatching { startActivity(KeepAliveHelper.createNotificationSettingsIntent(ctx)) }
                    .onFailure { runCatching { startActivity(KeepAliveHelper.createAppDetailsIntent(ctx)) } }
            }
        }
        refreshKeepAliveChecklist()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isCancelable = false
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        _binding = DialogOnboardingBinding.inflate(LayoutInflater.from(ctx))
        val palette = (activity as? MainActivity)?.currentPalette()
            ?: ThemeEngine.buildPalette(
                ThemeEngine.DEFAULT_SEED,
                ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO),
            )
        setupViews(palette)

        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(binding.root)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.let { win ->
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            win.setBackgroundDrawable(LiquidGlassViewHelper.buildDialogWindowBackground(ctx, palette))
            LiquidGlassViewHelper.enableWindowGlassBlur(win, blurRadiusPx = 72, dimAmount = 0.30f)
        }
        return dialog
    }

    override fun onResume() {
        super.onResume()
        refreshKeepAliveChecklist()
    }

    override fun onDismiss(dialog: DialogInterface) {
        checklistJob?.cancel()
        checklistJob = null
        super.onDismiss(dialog)
    }

    override fun onDestroyView() {
        checklistJob?.cancel()
        checklistJob = null
        super.onDestroyView()
        _binding = null
    }

    private fun setupViews(palette: cn.yeliyang.lxhwallpaper.domain.AppPalette) {
        val ctx = requireContext()
        val app = ctx.applicationContext as LxhApp
        val profile = KeepAliveHelper.currentProfile()
        val isSolar = BuildConfig.CADENCE == "solar_terms"

        // Let the dialog window's own rounded translucent glass + Android 12+ live blur shine cleanly
        binding.onboardingRoot.background = null
        binding.tvOnboardingEyebrow.text = "欢迎使用 ${BuildConfig.DISPLAY_NAME}"
        binding.tvOnboardingEyebrow.background = LiquidGlassViewHelper.buildPillBadge(ctx, palette.accentSoft)
        binding.tvOnboardingEyebrow.setTextColor(palette.accent)
        binding.tvOnboardingTitle.setTextColor(palette.ink)
        binding.tvOnboardingDesc.text = if (isSolar) {
            "选好壁纸生效范围并打开必要的后台保活，之后每逢官方更新节气图都会安静自动换上，不必反复折腾。"
        } else {
            "选好壁纸生效范围并打开必要的后台保活，之后每逢官方发布新作品都会安静自动换上，不必反复折腾。"
        }
        binding.tvOnboardingDesc.setTextColor(palette.inkSoft)
        binding.tvStep1Heading.setTextColor(palette.ink)
        binding.tvStep2Heading.setTextColor(palette.ink)

        binding.cardStep1.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 18f)
        LiquidGlassViewHelper.styleRadio(binding.rbBoth, palette)
        LiquidGlassViewHelper.styleRadio(binding.rbLock, palette)
        LiquidGlassViewHelper.styleRadio(binding.rbHome, palette)
        binding.swAutoUpdate.text = if (isSolar) "开启节气自动换壁纸" else "开启自动换壁纸"
        LiquidGlassViewHelper.styleSwitch(binding.swAutoUpdate, palette)

        binding.rowNotif.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 16f)
        binding.tvNotifTitle.setTextColor(palette.ink)
        binding.tvNotifDesc.setTextColor(palette.inkSoft)

        binding.rowBattery.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 16f)
        binding.tvBatteryTitle.setTextColor(palette.ink)
        binding.tvBatteryDesc.setTextColor(palette.inkSoft)

        binding.rowHibernation.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 16f)
        binding.tvHibernationTitle.setTextColor(palette.ink)
        binding.tvHibernationDesc.setTextColor(palette.inkSoft)

        binding.rowOemAutostart.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 16f)
        binding.tvOemTitle.setTextColor(palette.ink)
        binding.tvOemDesc.setTextColor(palette.inkSoft)

        binding.tvTargetError.setTextColor(palette.warnInk)

        binding.btnGrantNotif.applyLiquidStyle(palette, accent = false)
        binding.btnGrantBattery.applyLiquidStyle(palette, accent = false)
        binding.btnGrantHibernation.applyLiquidStyle(palette, accent = false)
        binding.btnOpenOemAutostart.applyLiquidStyle(palette, accent = false)
        binding.btnFinishAndApply.text = if (isSolar) "完成并立即换上最新节气" else "完成并立即换上最新壁纸"
        binding.btnFinishSaveOnly.text = if (isSolar) "仅保存设置（下次节气自动生效）" else "仅保存设置（下次更新自动生效）"
        binding.btnFinishAndApply.applyLiquidStyle(palette, accent = true)
        binding.btnFinishSaveOnly.applyLiquidStyle(palette, accent = false)

        binding.rgTarget.setOnCheckedChangeListener { _, _ ->
            binding.tvTargetError.visibility = View.GONE
        }

        binding.btnGrantNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                runCatching { startActivity(KeepAliveHelper.createNotificationSettingsIntent(ctx)) }
                    .onFailure { runCatching { startActivity(KeepAliveHelper.createAppDetailsIntent(ctx)) } }
            }
        }

        binding.btnGrantBattery.setOnClickListener {
            runCatching {
                startActivity(KeepAliveHelper.createBatteryWhitelistIntent(ctx))
            }.onFailure {
                startActivity(KeepAliveHelper.createAppDetailsIntent(ctx))
            }
        }

        if (KeepAliveHelper.shouldShowHibernationStep()) {
            binding.rowHibernation.visibility = View.VISIBLE
            binding.btnGrantHibernation.setOnClickListener {
                KeepAliveHelper.launchUnusedAppRestrictionsSettings(ctx)
            }
        } else {
            binding.rowHibernation.visibility = View.GONE
        }

        if (profile.requiresOemAutostartStep) {
            binding.rowOemAutostart.visibility = View.VISIBLE
            binding.tvOemTitle.text = "${profile.vendorLabel} 后台保活与自启动"
            binding.tvOemDesc.text = profile.guidanceText
            binding.btnOpenOemAutostart.setOnClickListener {
                app.applicationScope.launch {
                    app.prefs.markOemAutostartVisited()
                }
                KeepAliveHelper.launchOemAutostartSettings(ctx)
            }
        } else {
            binding.rowOemAutostart.visibility = View.GONE
        }

        binding.btnFinishAndApply.setOnClickListener { submit(applyImmediately = true) }
        binding.btnFinishSaveOnly.setOnClickListener { submit(applyImmediately = false) }
        refreshKeepAliveChecklist()
    }

    private fun refreshKeepAliveChecklist() {
        val b = _binding ?: return
        if (!isAdded) return
        val ctx = requireContext()
        val app = ctx.applicationContext as LxhApp

        val notifOk = KeepAliveHelper.isNotificationsGranted(ctx)
        b.btnGrantNotif.text = if (notifOk) "已开启" else "去开启"
        b.btnGrantNotif.isEnabled = !notifOk
        b.btnGrantNotif.alpha = if (notifOk) 0.55f else 1f

        val batteryOk = KeepAliveHelper.isBatteryOptimizationIgnored(ctx)
        b.btnGrantBattery.text = if (batteryOk) "已加入" else "一键加入"
        b.btnGrantBattery.isEnabled = !batteryOk
        b.btnGrantBattery.alpha = if (batteryOk) 0.55f else 1f

        if (KeepAliveHelper.shouldShowHibernationStep()) {
            val hibernationOk = KeepAliveHelper.isAppHibernationExempt(ctx)
            b.btnGrantHibernation.text = if (hibernationOk) "已关闭" else "去关闭"
            b.btnGrantHibernation.isEnabled = !hibernationOk
            b.btnGrantHibernation.alpha = if (hibernationOk) 0.55f else 1f
        }

        checklistJob?.cancel()
        checklistJob = lifecycleScope.launch {
            val visited = app.prefs.current().oemAutostartVisited
            val currentBinding = _binding ?: return@launch
            if (!isAdded) return@launch
            currentBinding.btnOpenOemAutostart.text = if (visited) "已前往" else "去设置"
        }
    }

    private fun selectedTarget(): WallpaperTarget? {
        val b = _binding ?: return null
        return when (b.rgTarget.checkedRadioButtonId) {
            b.rbBoth.id -> WallpaperTarget.BOTH
            b.rbLock.id -> WallpaperTarget.LOCK
            b.rbHome.id -> WallpaperTarget.HOME
            else -> null
        }
    }

    private fun submit(applyImmediately: Boolean) {
        val b = _binding ?: return
        val target = selectedTarget()
        if (target == null) {
            b.tvTargetError.visibility = View.VISIBLE
            return
        }
        val autoUpdate = b.swAutoUpdate.isChecked
        (activity as? Listener)?.onOnboardingFinished(
            target = target,
            autoUpdate = autoUpdate,
            applyImmediately = applyImmediately,
        )
        dismissAllowingStateLoss()
    }

    companion object {
        const val TAG = "OnboardingDialog"
    }
}
