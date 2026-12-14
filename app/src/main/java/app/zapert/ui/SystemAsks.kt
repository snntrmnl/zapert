package app.zapert.ui

import android.Manifest
import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import app.zapert.MainViewModel
import app.zapert.R
import app.zapert.core.StatusNotification
import app.zapert.core.ZapretTileService

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun openNotificationSettings(context: Context) {
    // only our channel is off: open that one, otherwise the app's notification settings
    val intent = if (StatusNotification.channelBlocked(context)) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_CHANNEL_ID, StatusNotification.CHANNEL_ID)
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}

/**
 * Returns `ask(fromSettings)`: makes notifications possible.
 * Android 13+: the permission dialog. The first start asks once; after a refusal only the settings
 * switch asks again, and when the system no longer shows the dialog it opens the app's notification
 * settings instead. Before 13 (or notifications switched off for the app): the settings screen.
 */
@Composable
internal fun rememberNotificationAsk(vm: MainViewModel): (Boolean) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.onNotificationPermission(granted)
    }
    return remember(context, launcher) {
        { fromSettings ->
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                val permission = Manifest.permission.POST_NOTIFICATIONS
                val activity = context.activity()
                val dialogGone = vm.notificationAsked && activity != null &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
                when {
                    !dialogGone && (fromSettings || !vm.notificationAsked) -> {
                        vm.markNotificationAsked()
                        launcher.launch(permission)
                    }
                    fromSettings -> openNotificationSettings(context)
                }
            } else if (fromSettings && !StatusNotification.allowed(context)) {
                openNotificationSettings(context)
            }
        }
    }
}

/** Android 13+: the system dialog "Add tile to Quick Settings". Older versions: how to add it by hand. */
internal fun addQuickSettingsTile(context: Context) {
    val manual = { Toast.makeText(context, R.string.qs_tile_manual, Toast.LENGTH_LONG).show() }
    if (Build.VERSION.SDK_INT < 33) return manual()
    val asked = runCatching {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, ZapretTileService::class.java),
            context.getString(R.string.app_name),
            Icon.createWithResource(context, R.drawable.ic_tile),
            context.mainExecutor,
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    Toast.makeText(context, R.string.qs_tile_already, Toast.LENGTH_SHORT).show()
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit  // the user decided
                else -> manual()  // the system could not show its dialog
            }
        }
    }.isSuccess
    if (!asked) manual()
}
