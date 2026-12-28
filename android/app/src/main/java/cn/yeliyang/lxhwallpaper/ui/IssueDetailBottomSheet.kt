package cn.yeliyang.lxhwallpaper.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.data.ImageVariant
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.databinding.SheetIssueDetailBinding
import cn.yeliyang.lxhwallpaper.domain.PaletteSeed
import cn.yeliyang.lxhwallpaper.domain.SchemeMode
import cn.yeliyang.lxhwallpaper.domain.SubjectBox
import cn.yeliyang.lxhwallpaper.domain.ThemeEngine
import coil.load
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.Locale
import kotlin.math.min

class IssueDetailBottomSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onApplyIssueRequested(issue: IssueItem)
        fun onSaveOriginalRequested(issue: IssueItem)
    }

    private var _binding: SheetIssueDetailBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetIssueDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        if (sheet != null) {
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val item = readIssueFromArguments(arguments)
        if (item == null) {
            dismissAllowingStateLoss()
            return
        }

        val ctx = requireContext()
        val isSolar = BuildConfig.CADENCE == "solar_terms"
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

        // Cap image frame height to 48% of viewport height so landscape tablets never clip action buttons
        val maxFramePx = min(
            LiquidGlassViewHelper.dpInt(ctx, 440f),
            (ctx.resources.displayMetrics.heightPixels * 0.48f).toInt().coerceAtLeast(LiquidGlassViewHelper.dpInt(ctx, 200f)),
        )
        binding.detailImageFrame.layoutParams = binding.detailImageFrame.layoutParams.apply {
            height = maxFramePx
        }

        binding.detailImage.contentDescription = if (isSolar) "节气壁纸大图" else "作品壁纸大图"
        binding.detailTitle.text = item.title
        binding.detailTitle.setTextColor(palette.ink)
        val mb = String.format(Locale.US, "%.2f MB", item.orig.sizeBytes / (1024.0 * 1024.0))
        binding.detailMeta.text = "${item.date}  ·  原图 ${item.orig.w}×${item.orig.h}（$mb）  ·  ${item.sourceCredit}"
        binding.detailMeta.setTextColor(palette.inkSoft)
        binding.detailNote.text = if (isSolar) {
            "手动应用往期壁纸后，后台不会把它覆盖回当前最新期，直到下一次官方发布全新节气图时才会自动切新。"
        } else {
            "手动应用往期壁纸后，后台不会把它覆盖回当前最新期，直到下一次官方发布全新作品时才会自动切新。"
        }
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

        private const val ARG_ID = "id"
        private const val ARG_DATE = "date"
        private const val ARG_TITLE = "title"
        private const val ARG_REV = "rev"
        private const val ARG_PUBLISHED_AT = "published_at"
        private const val ARG_SOURCE_CREDIT = "source_credit"
        private const val ARG_SOURCE_URL = "source_url"
        private const val ARG_SB_X = "sb_x"
        private const val ARG_SB_Y = "sb_y"
        private const val ARG_SB_W = "sb_w"
        private const val ARG_SB_H = "sb_h"
        private const val ARG_HAS_PALETTE = "has_palette"
        private const val ARG_PAL_AMB = "pal_amb"
        private const val ARG_PAL_ACC = "pal_acc"
        private const val ARG_PAL_SAT = "pal_sat"

        fun newInstance(item: IssueItem): IssueDetailBottomSheet {
            return IssueDetailBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_ID, item.id)
                    putString(ARG_DATE, item.date)
                    putString(ARG_TITLE, item.title)
                    putInt(ARG_REV, item.rev)
                    putString(ARG_PUBLISHED_AT, item.publishedAt)
                    putString(ARG_SOURCE_CREDIT, item.sourceCredit)
                    putString(ARG_SOURCE_URL, item.sourceUrl)
                    putDouble(ARG_SB_X, item.subjectBox.x)
                    putDouble(ARG_SB_Y, item.subjectBox.y)
                    putDouble(ARG_SB_W, item.subjectBox.w)
                    putDouble(ARG_SB_H, item.subjectBox.h)
                    putVariant("thumb", item.thumb)
                    putVariant("display", item.display)
                    putVariant("orig", item.orig)
                    val pal = item.palette
                    putBoolean(ARG_HAS_PALETTE, pal != null)
                    if (pal != null) {
                        putFloat(ARG_PAL_AMB, pal.ambientHue)
                        putFloat(ARG_PAL_ACC, pal.accentHue)
                        putFloat(ARG_PAL_SAT, pal.accentSat)
                    }
                }
            }
        }

        private fun Bundle.putVariant(prefix: String, v: ImageVariant) {
            putString("${prefix}_url", v.url)
            putInt("${prefix}_w", v.w)
            putInt("${prefix}_h", v.h)
            putString("${prefix}_mime", v.mime)
            putLong("${prefix}_size", v.sizeBytes)
            putString("${prefix}_sha", v.sha256)
        }

        private fun Bundle.getVariant(prefix: String): ImageVariant? {
            val url = getString("${prefix}_url") ?: return null
            val mime = getString("${prefix}_mime") ?: return null
            val sha = getString("${prefix}_sha") ?: return null
            return ImageVariant(
                url = url,
                w = getInt("${prefix}_w"),
                h = getInt("${prefix}_h"),
                mime = mime,
                sizeBytes = getLong("${prefix}_size"),
                sha256 = sha,
            )
        }

        private fun readIssueFromArguments(args: Bundle?): IssueItem? {
            if (args == null) return null
            val id = args.getString(ARG_ID) ?: return null
            val date = args.getString(ARG_DATE) ?: return null
            val title = args.getString(ARG_TITLE) ?: return null
            val thumb = args.getVariant("thumb") ?: return null
            val display = args.getVariant("display") ?: return null
            val orig = args.getVariant("orig") ?: return null
            val palette = if (args.getBoolean(ARG_HAS_PALETTE, false)) {
                PaletteSeed(
                    ambientHue = args.getFloat(ARG_PAL_AMB),
                    accentHue = args.getFloat(ARG_PAL_ACC),
                    accentSat = args.getFloat(ARG_PAL_SAT),
                )
            } else {
                null
            }
            return IssueItem(
                id = id,
                date = date,
                title = title,
                rev = args.getInt(ARG_REV, 1),
                publishedAt = args.getString(ARG_PUBLISHED_AT, ""),
                sourceCredit = args.getString(ARG_SOURCE_CREDIT, ""),
                sourceUrl = args.getString(ARG_SOURCE_URL),
                subjectBox = SubjectBox(
                    x = args.getDouble(ARG_SB_X),
                    y = args.getDouble(ARG_SB_Y),
                    w = args.getDouble(ARG_SB_W),
                    h = args.getDouble(ARG_SB_H),
                ),
                thumb = thumb,
                display = display,
                orig = orig,
                palette = palette,
            )
        }
    }
}
