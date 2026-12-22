package com.novafx.player.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.novafx.player.R
import com.novafx.player.data.PlayerPrefs
import com.novafx.player.data.VideoScanner
import com.novafx.player.model.VideoItem
import java.util.concurrent.Executors

class VideoAdapter(
    private val prefs: PlayerPrefs,
    private val onClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoAdapter.Holder>() {

    private var videos: List<VideoItem> = emptyList()
    private val thumbExecutor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cache = LruCache<Long, Bitmap>(64)

    fun submit(list: List<VideoItem>) {
        videos = list
        notifyDataSetChanged()
    }

    fun shutdown() {
        thumbExecutor.shutdownNow()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = videos.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = videos[position]
        holder.tvTitle.text = item.title
        holder.tvDuration.text = VideoScanner.formatDuration(item.durationMs)
        val res = if (item.width > 0 && item.height > 0) "${item.width}×${item.height} • " else ""
        holder.tvMeta.text = "$res${VideoScanner.formatSize(item.sizeBytes)}"

        val resume = prefs.getResumePosition(item.uri.toString())
        if (resume > 2000L && item.durationMs > 0L) {
            holder.pbResume.visibility = View.VISIBLE
            holder.pbResume.progress = ((resume * 100L) / item.durationMs).toInt().coerceIn(1, 99)
        } else {
            holder.pbResume.visibility = View.GONE
        }

        holder.ivThumb.tag = item.id
        val cached = cache.get(item.id)
        if (cached != null) {
            holder.ivThumb.setImageBitmap(cached)
        } else {
            holder.ivThumb.setImageResource(R.drawable.ic_video)
            val appCtx = holder.itemView.context.applicationContext
            thumbExecutor.execute {
                val bmp = VideoScanner.loadThumbnail(appCtx, item)
                if (bmp != null) {
                    cache.put(item.id, bmp)
                    mainHandler.post {
                        if (holder.ivThumb.tag == item.id) {
                            holder.ivThumb.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }
        holder.itemView.setOnClickListener { onClick(item) }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        val tvDuration: TextView = view.findViewById(R.id.tvDuration)
        val pbResume: ProgressBar = view.findViewById(R.id.pbResume)
        val tvTitle: TextView = view.findViewById(R.id.tvVideoTitle)
        val tvMeta: TextView = view.findViewById(R.id.tvVideoMeta)
    }
}
