@file:Suppress("unused", "UNUSED_PARAMETER")

package androidx.core.app

import android.content.Context
import ro.voxify.app.work.Reminder

class NotificationManagerCompat private constructor() {
    fun areNotificationsEnabled() = Reminder.allowed
    companion object { fun from(context: Context) = NotificationManagerCompat() }
}
