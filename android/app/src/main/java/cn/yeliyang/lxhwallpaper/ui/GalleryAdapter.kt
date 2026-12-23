package cn.yeliyang.lxhwallpaper.ui

import android.annotation.SuppressLint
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
 * Clean 2-column vertical Photo Library ("节气图库") adapter styled with
 * frosted rounded glass frames matching the Web's artwork-adaptive palette.
 */
class GalleryAdapter(
    private var palette: AppPalette,
    private val onClick: (IssueItem) -> Unit,
) : ListAdapter<IssueItem, GalleryAdapter.ViewHolder>(DIFF) {

    private var latestIssueId: String? = null

    @SuppressLint("NotifyDataSetChanged")
    fun updateStyle(newPalette: AppPalette, latestId: String?) {
        val changed = newPalette != palette || latestId != latestIssueId
        palette = newPalette
        latestIssueId = latestId
        if (changed) {
            notifyDataSetChanged()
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

    class ViewHolder(
        private val binding: ItemGalleryIssueBinding,
        private val onClick: (IssueItem) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: IssueItem, palette: AppPalette, isLatest: Boolean) {
            val ctx = binding.root.context
            binding.itemCard.background = LiquidGlassViewHelper.buildGlassSurface(
                ctx,
                palette,
                cornerRadiusDp = 20f,
            )
            binding.itemThumb.setBackgroundColor(palette.bg)
            binding.itemTitle.text = item.title
            binding.itemTitle.setTextColor(palette.ink)
            binding.itemDate.text = item.date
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

            val thumbUrl = "${BuildConfig.SITE_URL.trimEnd('/')}${item.thumb.url}"
            binding.itemThumb.load(thumbUrl) {
                crossfade(true)
            }
            binding.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<IssueItem>() {
            override fun areItemsTheSame(oldItem: IssueItem, newItem: IssueItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: IssueItem, newItem: IssueItem): Boolean =
                oldItem == newItem
        }
    }
}
