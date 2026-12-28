package cn.yeliyang.lxhwallpaper.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.databinding.ItemGalleryIssueBinding
import cn.yeliyang.lxhwallpaper.domain.AppPalette
import coil.load

/**
 * Clean 2-column vertical Photo Library adapter styled with frosted rounded glass frames
 * matching the Web's artwork-adaptive palette. Uses payload-based style updates so theme
 * toggles never reload Coil thumbnails or cause image flicker.
 */
class GalleryAdapter(
    private var palette: AppPalette,
    private val onClick: (IssueItem) -> Unit,
) : ListAdapter<IssueItem, GalleryAdapter.ViewHolder>(DIFF) {

    private var latestIssueId: String? = null

    fun updateStyle(newPalette: AppPalette, latestId: String?) {
        val changed = newPalette != palette || latestId != latestIssueId
        palette = newPalette
        latestIssueId = latestId
        if (changed && itemCount > 0) {
            notifyItemRangeChanged(0, itemCount, PAYLOAD_STYLE)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemGalleryIssueBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        LiquidGlassViewHelper.clipRoundedCorners(binding.itemThumb, 15f)
        LiquidGlassViewHelper.attachLiquidPressFeedback(binding.itemCard, pressScale = 0.97f)
        return ViewHolder(binding, onClick)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, palette, item.id == latestIssueId)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_STYLE)) {
            val item = getItem(position)
            holder.bindStyleOnly(palette, item.id == latestIssueId)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    class ViewHolder(
        private val binding: ItemGalleryIssueBinding,
        private val onClick: (IssueItem) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bindStyleOnly(palette: AppPalette, isLatest: Boolean) {
            val ctx = binding.root.context
            binding.itemCard.background = LiquidGlassViewHelper.buildGlassSurface(
                ctx,
                palette,
                cornerRadiusDp = 20f,
            )
            binding.itemThumb.setBackgroundColor(palette.bg)
            binding.itemTitle.setTextColor(palette.ink)
            binding.itemDate.setTextColor(palette.inkFaint)

            if (isLatest) {
                binding.itemLatestTag.visibility = View.VISIBLE
                binding.itemLatestTag.background = LiquidGlassViewHelper.buildPillBadge(
                    ctx,
                    palette.surfaceStrong,
                    palette.surfaceBorder,
                )
                binding.itemLatestTag.setTextColor(palette.accent)
            } else {
                binding.itemLatestTag.visibility = View.GONE
            }
        }

        fun bind(item: IssueItem, palette: AppPalette, isLatest: Boolean) {
            bindStyleOnly(palette, isLatest)
            binding.itemTitle.text = item.title
            binding.itemDate.text = item.date
            binding.itemThumb.contentDescription = if (BuildConfig.CADENCE == "solar_terms") {
                "${item.title} 节气图缩略图"
            } else {
                "${item.title} 作品缩略图"
            }

            val thumbUrl = "${BuildConfig.SITE_URL.trimEnd('/')}${item.thumb.url}"
            binding.itemThumb.load(thumbUrl) {
                crossfade(true)
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private const val PAYLOAD_STYLE = "payload_style"

        private val DIFF = object : DiffUtil.ItemCallback<IssueItem>() {
            override fun areItemsTheSame(oldItem: IssueItem, newItem: IssueItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: IssueItem, newItem: IssueItem): Boolean =
                oldItem == newItem
        }
    }
}
