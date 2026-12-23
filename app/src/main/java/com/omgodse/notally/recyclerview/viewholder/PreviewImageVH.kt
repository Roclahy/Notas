package com.omgodse.notally.recyclerview.viewholder

import com.omgodse.notally.recyclerview.SecureImages
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.omgodse.notally.databinding.RecyclerPreviewImageBinding
import java.io.File

class PreviewImageVH(private val binding: RecyclerPreviewImageBinding, onClick: ((position: Int) -> Unit)) :
    RecyclerView.ViewHolder(binding.root) {

    init {
        binding.root.setOnClickListener { onClick(adapterPosition) }
    }

    fun bind(file: File?) {
        binding.Message.visibility = View.GONE

        SecureImages.load(binding.ImageView, file) { binding.Message.visibility = View.VISIBLE }
    }
}
