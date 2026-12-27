package com.cutedog.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.cutedog.app.pet.OverlayService

/** Automatic starts are silent. Only an explicit button press can request other permissions. */
internal fun Context.summonPet(onStarted: (() -> Unit)? = null) {
    try {
        OverlayService.startFromActivity(this)
    } catch (_: IllegalStateException) {
        if (onStarted != null) message("请在应用前台再次召唤桌宠。")
        return
    } catch (_: SecurityException) {
        if (onStarted != null) message("系统未允许启动桌宠，请检查悬浮窗权限。")
        return
    }
    if (onStarted != null) {
        onStarted()
        message("桌宠已启动。双击小狗就能互动。")
    }
}

internal class PetLauncher(
    val allowed: Boolean,
    val start: () -> Unit
)

/** A user-initiated permission request, shared by the home page and pet settings. */
@Composable
internal fun rememberPetLauncher(onStarted: () -> Unit = {}): PetLauncher {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = Settings.canDrawOverlays(context)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = Settings.canDrawOverlays(context)
        if (allowed) context.summonPet(onStarted)
        else context.message("悬浮窗权限尚未开启，随时可以回来召唤。")
    }
    return PetLauncher(allowed) {
        if (Settings.canDrawOverlays(context)) context.summonPet(onStarted)
        else try {
            permission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        } catch (_: ActivityNotFoundException) {
            context.message("请在系统设置里为 CuteDog 开启悬浮窗权限。")
        } catch (_: SecurityException) {
            context.message("请在系统设置里为 CuteDog 开启悬浮窗权限。")
        }
    }
}
