package com.novafx.player.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.novafx.player.R
import com.novafx.player.data.VideoScanner
import com.novafx.player.model.VideoFolder

class FolderAdapter(
    private val onClick: (VideoFolder) -> Unit
) : RecyclerView.Adapter<FolderAdapter.Holder>() {

    private var folders: List<VideoFolder> = emptyList()

    fun submit(list: List<VideoFolder>) {
        folders = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = folders.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val folder = folders[position]
        holder.tvName.text = folder.name
        val count = folder.videos.size
        holder.tvMeta.text = "$count видео • ${VideoScanner.formatSize(folder.totalSizeBytes)}"
        holder.itemView.setOnClickListener { onClick(folder) }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvFolderName)
        val tvMeta: TextView = view.findViewById(R.id.tvFolderMeta)
    }
}
