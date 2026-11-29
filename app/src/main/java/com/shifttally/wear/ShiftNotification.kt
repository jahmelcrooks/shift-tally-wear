package com.shifttally.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.shifttally.wear.data.Shift
import com.shifttally.wear.data.Store
import com.shifttally.wear.data.Weeks

/** A running stopwatch notification while you're on the clock. */
object ShiftNotification {
    private const val CHANNEL = "on_the_clock"
    private const val ID = 1001

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun refresh(context: Context) {
        val active = Store.activeShift()
        if (active != null) show(context, active) else hide(context)
    }

    @SuppressLint("MissingPermission")
    private fun show(context: Context, shift: Shift) {
        if (!canPost(context)) return
        val nm = NotificationManagerCompat.from(context)
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("On the clock")
                .build()
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val name = Weeks.jobName(Store.state.value, shift)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_clock)
            .setContentTitle("On the clock: $name")
            .setContentText("${Weeks.money(shift.rate)}/hr")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setUsesChronometer(true)
            .setWhen(shift.start)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setContentIntent(open)
            .build()
        nm.notify(ID, n)
    }

    private fun hide(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
