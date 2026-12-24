package com.lirix.app.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lirix.app.R
import com.lirix.app.ingestion.NotificationListener
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Onboarding and permission request banner/screen for NowPlayingScreen (SPEC-UI-MOBILE-2.0 / TASK-UI-MOB-02).
 * Automatically detects permission grant on resume.
 */
@Composable
fun PermissionRequestBanner(
    modifier: Modifier = Modifier,
    onPermissionGranted: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isGranted by remember {
        mutableStateOf(NotificationListener.isPermissionGranted(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = NotificationListener.isPermissionGranted(context)
                isGranted = granted
                if (granted) {
                    onPermissionGranted()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    if (!isGranted) StateCard(
        LirixIcons.Settings, stringResource(R.string.state_access_title), stringResource(R.string.state_access_text),
        modifier.background(LirixThemeTokens.colors.appBackground),
        primary = StateAction(stringResource(R.string.state_access_open), tag = "player-open-access", onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {
                // Some firmwares have no such page: the page of the app leads there too.
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        })
    )
}
