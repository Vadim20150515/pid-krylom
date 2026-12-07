package ua.pidkrylom

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Адміністратор пристрою: блокування екрана й захист від видалення. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Якщо вимкнути це, батьки отримають сповіщення, що захист «Під Крилом» вимкнено."
}
