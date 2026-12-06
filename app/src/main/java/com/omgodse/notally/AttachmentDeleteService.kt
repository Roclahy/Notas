package com.omgodse.notally

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.omgodse.notally.miscellaneous.IO
import com.omgodse.notally.security.SecureMedia
import com.omgodse.notally.room.Attachment
import com.omgodse.notally.room.Audio
import com.omgodse.notally.room.Converters
import com.omgodse.notally.room.Image
import com.omgodse.notally.room.NotallyDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AttachmentDeleteService : Service() {

    private val scope = MainScope()
    private val channel = Channel<ArrayList<Attachment>>(Channel.UNLIMITED)
    @Volatile private var lastStartId = 0

    override fun onCreate() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = Notification.Builder(application)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = "com.omgodse.fileUpdates"
            val channel = NotificationChannel(channelId, "Backups and Images", NotificationManager.IMPORTANCE_DEFAULT)
            manager.createNotificationChannel(channel)
            builder.setChannelId(channelId)
        }

        builder.setContentTitle(getString(R.string.deleting_images))
        builder.setSmallIcon(R.drawable.notification_delete)
        builder.setProgress(0, 0, true)
        builder.setOnlyAlertOnce(true)

        /*
        Prevent user from dismissing notification in Android 13 (33) and above
        https://developer.android.com/guide/components/foreground-services#user-dismiss-notification
         */
        builder.setOngoing(true)

        /*
        On Android 12 (31) and above, the system waits 10 seconds before showing the notification.
        https://developer.android.com/guide/components/foreground-services#notification-immediate
         */
        startForeground(1, builder.build())

        scope.launch {
            withContext(Dispatchers.IO) {
                val database = NotallyDatabase.getDatabase(application)
                while (true) {
                    val attachments = channel.receive()
                    val imageRoot = IO.getExternalImagesDirectory(application)
                    val audioRoot = IO.getExternalAudioDirectory(application)
                    // Otra nota (p. ej. un duplicado) puede seguir usando el archivo.
                    val dao = database.getBaseNoteDao()
                    val usedImages = dao.getAllImages().flatMap { Converters.jsonToImages(it) }
                        .mapTo(HashSet()) { it.name }
                    val usedAudios = dao.getAllAudios().flatMap { Converters.jsonToAudios(it) }
                        .mapTo(HashSet()) { it.name }
                    attachments.forEachIndexed { index, attachment ->
                        val file = when (attachment) {
                            is Audio -> if (audioRoot != null && attachment.name !in usedAudios)
                                File(audioRoot, attachment.name) else null
                            is Image -> if (imageRoot != null && attachment.name !in usedImages)
                                File(imageRoot, attachment.name) else null
                        }
                        if (file != null && file.exists()) {
                            file.delete()
                            File(File(application.cacheDir, "secure_view/${file.parentFile?.name}"),
                                file.name).delete()
                        }
                        builder.setContentText(getString(R.string.count, index + 1, attachments.size))
                        builder.setProgress(attachments.size, index + 1, false)
                        manager.notify(1, builder.build())
                    }
                    // Se lee el id antes de comprobar la cola: si llega otra
                    // petición después, Android ignora este stopSelf.
                    val startId = lastStartId
                    if (channel.isEmpty) stopSelf(startId)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val list = intent?.getParcelableArrayListExtra<Attachment>(EXTRA_ATTACHMENTS)
        // Primero se encola y luego se publica el id (ver stopSelf arriba).
        if (list != null) channel.trySend(list)
        lastStartId = startId
        if (list == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_ATTACHMENTS = "com.omgodse.notally.EXTRA_ATTACHMENTS"

        fun start(app: Application, list: ArrayList<out Attachment>) {
            val intent = Intent(app, AttachmentDeleteService::class.java)
            intent.putParcelableArrayListExtra(EXTRA_ATTACHMENTS, list)
            ContextCompat.startForegroundService(app, intent)
        }
    }
}