package com.omgodse.notally.recyclerview

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.omgodse.notally.R
import com.omgodse.notally.security.SecureMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Muestra una imagen cifrada sin descifrarla en el hilo que dibuja la pantalla. */
object SecureImages {

    fun load(view: ImageView, file: File?, onFailed: () -> Unit = {}) {
        clear(view)
        val app = view.context.applicationContext as Application
        val job = CoroutineScope(Dispatchers.Main.immediate).launch {
            val readable = if (file == null) null else withContext(Dispatchers.IO) {
                try { SecureMedia.readableFile(app, file) } catch (_: Exception) { null }
            }
            if (isGone(view.context)) return@launch
            Glide.with(view)
                .load(readable)
                .centerCrop()
                .transition(DrawableTransitionOptions.withCrossFade())
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .listener(object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?, model: Any?, target: Target<Drawable>?, isFirstResource: Boolean
                    ): Boolean {
                        onFailed()
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable?, model: Any?, target: Target<Drawable>?,
                        dataSource: DataSource?, isFirstResource: Boolean
                    ) = false
                })
                .into(view)
        }
        view.setTag(R.id.notas_image_job, job)
    }

    fun clear(view: ImageView) {
        (view.getTag(R.id.notas_image_job) as? Job)?.cancel()
        view.setTag(R.id.notas_image_job, null)
        if (!isGone(view.context)) Glide.with(view).clear(view)
    }

    private fun isGone(context: Context): Boolean {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current.isDestroyed
            current = current.baseContext
        }
        return false
    }
}
