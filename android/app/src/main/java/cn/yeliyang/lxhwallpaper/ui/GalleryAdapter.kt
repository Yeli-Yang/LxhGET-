package cn.yeliyang.lxhwallpaper.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import cn.yeliyang.lxhwallpaper.BuildConfig
import cn.yeliyang.lxhwallpaper.data.IssueItem
import cn.yeliyang.lxhwallpaper.databinding.ItemGalleryIssueBinding
import coil.load

class GalleryAdapter(
    private val onClick: (IssueItem) -> Unit,
) : ListAdapter<IssueItem, GalleryAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemGalleryIssueBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding, onClick)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ViewHolder(
        private val binding: ItemGalleryIssueBinding,
        private val onClick: (IssueItem) -> Unit,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: IssueItem) {
            binding.itemTitle.text = item.title
            binding.itemDate.text = item.date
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
