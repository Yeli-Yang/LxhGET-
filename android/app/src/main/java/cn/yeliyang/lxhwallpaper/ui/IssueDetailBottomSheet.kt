package cn.yeliyang.lxhwallpaper.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.databinding.SheetIssueDetailBinding
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import coil.load
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.Locale

class IssueDetailBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onApplyIssueRequested(issue: IssueItem)
        fun onSaveOriginalRequested(issue: IssueItem)
    }

    private var _binding: SheetIssueDetailBinding? = null
    private val binding get() = _binding!!

    private var issue: IssueItem? = null

    fun setIssue(item: IssueItem) {
        this.issue = item
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetIssueDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val item = issue
        if (item == null) {
            dismissAllowingStateLoss()
            return
        }

        val ctx = requireContext()
        val palette = (activity as? MainActivity)?.currentPalette()
            ?: ThemeEngine.buildPalette(
                ThemeEngine.DEFAULT_SEED,
                ThemeEngine.resolveSchemeForMode(SchemeMode.AUTO),
            )

        LiquidGlassViewHelper.enableWindowGlassBlur(dialog?.window, blurRadiusPx = 72, dimAmount = 0.30f)
        binding.detailSheetRoot.background = LiquidGlassViewHelper.buildSheetBackground(ctx, palette)
        binding.detailHandle.background = LiquidGlassViewHelper.buildPillBadge(ctx, palette.surfaceBorder)
        binding.detailImageFrame.background = LiquidGlassViewHelper.buildInnerGlassCard(ctx, palette, cornerRadiusDp = 22f)
        LiquidGlassViewHelper.clipRoundedCorners(binding.detailImage, 16f)

        binding.detailTitle.text = item.title
        binding.detailTitle.setTextColor(palette.ink)
        val mb = String.format(Locale.US, "%.2f MB", item.orig.sizeBytes / (1024.0 * 1024.0))
        binding.detailMeta.text = "${item.date}  ·  原图 ${item.orig.w}×${item.orig.h}（$mb）  ·  ${item.sourceCredit}"
        binding.detailMeta.setTextColor(palette.inkSoft)
        binding.detailNote.setTextColor(palette.inkFaint)

        binding.btnDetailApply.applyLiquidStyle(palette, accent = true)
        binding.btnDetailSave.applyLiquidStyle(palette, accent = false)

        val previewUrl = "${BuildConfig.SITE_URL.trimEnd('/')}${item.display.url}"
        binding.detailImage.load(previewUrl) {
            crossfade(true)
        }

        binding.btnDetailApply.setOnClickListener {
            (activity as? Listener)?.onApplyIssueRequested(item)
            dismissAllowingStateLoss()
        }
        binding.btnDetailSave.setOnClickListener {
            (activity as? Listener)?.onSaveOriginalRequested(item)
            dismissAllowingStateLoss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "IssueDetailSheet"
    }
}
