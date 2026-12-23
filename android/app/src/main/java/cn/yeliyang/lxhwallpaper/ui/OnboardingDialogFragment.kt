package cn.yeliyang.lxhwallpaper.ui

import android.Manifest
import android.app.Dialog
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import cn.yeliyang.lxhwallpaper.LxhApp
import cn.yeliyang.lxhwallpaper.databinding.DialogOnboardingBinding
import cn.yeliyang.lxhwallpaper.domain.WallpaperTarget
import cn.yeliyang.lxhwallpaper.wallpaper.KeepAliveHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
        _binding = DialogOnboardingBinding.inflate(LayoutInflater.from(requireContext()))
        setupViews()
        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .setCancelable(false)
            .create()
    }

    override fun onResume() {
        super.onResume()
        refreshKeepAliveChecklist()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun setupViews() {
        val ctx = requireContext()
        val app = ctx.applicationContext as LxhApp
        val profile = KeepAliveHelper.currentProfile()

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

        if (profile.requiresOemAutostartStep) {
            binding.rowOemAutostart.visibility = View.VISIBLE
            binding.tvOemTitle.text = "${profile.vendorLabel} 后台保活与自启动"
            binding.tvOemDesc.text = profile.guidanceText
            binding.btnOpenOemAutostart.setOnClickListener {
                lifecycleScope.launch {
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
        if (_binding == null || !isAdded) return
        val ctx = requireContext()
        val app = ctx.applicationContext as LxhApp

        val notifOk = KeepAliveHelper.isNotificationsGranted(ctx)
        binding.btnGrantNotif.text = if (notifOk) "已开启" else "去开启"
        binding.btnGrantNotif.isEnabled = !notifOk

        val batteryOk = KeepAliveHelper.isBatteryOptimizationIgnored(ctx)
        binding.btnGrantBattery.text = if (batteryOk) "已加入" else "一键加入"
        binding.btnGrantBattery.isEnabled = !batteryOk

        lifecycleScope.launch {
            val visited = app.prefs.current().oemAutostartVisited
            if (_binding != null) {
                binding.btnOpenOemAutostart.text = if (visited) "已前往" else "去设置"
            }
        }
    }

    private fun selectedTarget(): WallpaperTarget? {
        return when (binding.rgTarget.checkedRadioButtonId) {
            binding.rbBoth.id -> WallpaperTarget.BOTH
            binding.rbLock.id -> WallpaperTarget.LOCK
            binding.rbHome.id -> WallpaperTarget.HOME
            else -> null
        }
    }

    private fun submit(applyImmediately: Boolean) {
        val target = selectedTarget()
        if (target == null) {
            binding.tvTargetError.visibility = View.VISIBLE
            return
        }
        val autoUpdate = binding.swAutoUpdate.isChecked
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
