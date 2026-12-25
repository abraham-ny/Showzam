package com.vitalsoft.showzam.feature.listening

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.workers.Workers

/** Keeps microphone access while the user switches to whatever is playing. Started only from a visible screen. */
class ListeningService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            container.session.finishListening()
            return START_NOT_STICKY
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ListeningService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, Workers.LISTENING_CHANNEL)
            .setSmallIcon(R.drawable.ic_wave)
            .setContentTitle(getString(R.string.listening_title, getString(R.string.app_name)))
            .setContentText(getString(R.string.listening_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .setOngoing(true)
            .build()
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, 1, notification, type)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        val session = container.session
        if (!session.busy) session.startListening { stopSelf() }
        else if (session.state.value.stage != Stage.LISTENING) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // If the system kills the service mid-recording, finish with what was heard.
        container.session.finishListening()
        super.onDestroy()
    }

    companion object {
        private const val STOP = "stop"
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, ListeningService::class.java))
    }
}
