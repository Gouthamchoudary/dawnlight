package com.dawnlight.smartalarm.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Text
import com.dawnlight.smartalarm.BuildConfig
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.data.Settings as AppSettings
import com.dawnlight.smartalarm.sleep.Sensitivity
import com.dawnlight.smartalarm.ui.theme.Dawn

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChange: (AppSettings) -> Unit,
    onTestAlarm: () -> Unit,
    onPermissions: () -> Unit,
    onScience: () -> Unit,
) {
    ListScreen {
        item { Header(stringResource(R.string.settings_title)) }
        item {
            FilledTonalButton(
                onClick = {
                    val opts = listOf(20, 30, 40, 60, 90)
                    onChange(settings.copy(preRollMinutes = opts[(opts.indexOf(settings.preRollMinutes) + 1) % opts.size]))
                },
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_moon, Dawn.Lavender) },
                label = { Text(stringResource(R.string.pre_roll)) },
                secondaryLabel = { Text(stringResource(R.string.pre_roll_value, settings.preRollMinutes)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = {
                    val all = Sensitivity.entries
                    onChange(settings.copy(sensitivity = all[(settings.sensitivity.ordinal + 1) % all.size]))
                },
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_waves, Dawn.Aqua) },
                label = { Text(stringResource(R.string.sensitivity)) },
                secondaryLabel = {
                    Text(
                        stringResource(
                            when (settings.sensitivity) {
                                Sensitivity.GENTLE -> R.string.sensitivity_gentle
                                Sensitivity.BALANCED -> R.string.sensitivity_balanced
                                Sensitivity.EAGER -> R.string.sensitivity_eager
                            },
                        ),
                    )
                },
            )
        }
        item {
            FilledTonalButton(
                onClick = onTestAlarm,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_alarm) },
                label = { Text(stringResource(R.string.test_alarm)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = onPermissions,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_shield, Dawn.TextDim) },
                label = { Text(stringResource(R.string.permissions)) },
            )
        }
        item {
            FilledTonalButton(
                onClick = onScience,
                modifier = Modifier.fillMaxWidth(),
                icon = { ButtonIcon(R.drawable.ic_info, Dawn.TextDim) },
                label = { Text(stringResource(R.string.about_science)) },
            )
        }
        item { BodyText(stringResource(R.string.version, BuildConfig.VERSION_NAME)) }
    }
}

@Composable
fun ScienceScreen() {
    ListScreen {
        item { Header(stringResource(R.string.science_title)) }
        listOf(R.string.science_1, R.string.science_2, R.string.science_3, R.string.science_4).forEach { id ->
            item { BodyText(stringResource(id), color = Dawn.Text) }
        }
        item { BodyText(stringResource(R.string.science_5)) }
    }
}

private val HEART_PERMISSION =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS
private val BACKGROUND_PERMISSION =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" else "android.permission.BODY_SENSORS_BACKGROUND"

@Composable
fun PermissionScreen(onContinue: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    @Suppress("UNUSED_EXPRESSION") refresh // re-read permission state when this changes

    val heart = granted(HEART_PERMISSION)
    val background = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(BACKGROUND_PERMISSION)
    val notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(Manifest.permission.POST_NOTIFICATIONS)
    val fullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    ListScreen(edgeLabel = stringResource(R.string.perm_continue), onEdge = onContinue) {
        item { Header(stringResource(R.string.perm_title)) }
        item { BodyText(stringResource(R.string.perm_body)) }
        item {
            PermissionRow(R.string.perm_notifications, R.string.perm_notifications_sub, notifications) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        item { PermissionRow(R.string.perm_heart, R.string.perm_heart_sub, heart) { launcher.launch(HEART_PERMISSION) } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                PermissionRow(R.string.perm_background, R.string.perm_background_sub, background, enabled = heart) {
                    launcher.launch(BACKGROUND_PERMISSION)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            item {
                PermissionRow(R.string.perm_fullscreen, R.string.perm_fullscreen_sub, fullScreen) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()),
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(title: Int, subtitle: Int, granted: Boolean, enabled: Boolean = true, onRequest: () -> Unit) {
    FilledTonalButton(
        onClick = { if (!granted) onRequest() },
        enabled = enabled || granted,
        modifier = Modifier.fillMaxWidth(),
        icon = { ButtonIcon(if (granted) R.drawable.ic_check else R.drawable.ic_shield, if (granted) Dawn.Aqua else Dawn.Sunrise) },
        label = { Text(stringResource(title)) },
        secondaryLabel = { Text(if (granted) stringResource(R.string.perm_granted) else stringResource(subtitle)) },
    )
}
