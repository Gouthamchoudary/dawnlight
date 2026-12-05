package com.dawnlight.smartalarm.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.dawnlight.smartalarm.alarm.AlarmScheduler
import com.dawnlight.smartalarm.data.Alarm
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.data.SessionStore
import com.dawnlight.smartalarm.service.AlarmRingService
import com.dawnlight.smartalarm.service.SleepTrackingService
import com.dawnlight.smartalarm.sleep.SleepStage
import com.dawnlight.smartalarm.sleep.WakeReason
import com.dawnlight.smartalarm.ui.screens.DaysScreen
import com.dawnlight.smartalarm.ui.screens.EditAlarmScreen
import com.dawnlight.smartalarm.ui.screens.HomeScreen
import com.dawnlight.smartalarm.ui.screens.PermissionScreen
import com.dawnlight.smartalarm.ui.screens.ReportScreen
import com.dawnlight.smartalarm.ui.screens.ScienceScreen
import com.dawnlight.smartalarm.ui.screens.SettingsScreen
import com.dawnlight.smartalarm.ui.screens.TimePickerScreen
import com.dawnlight.smartalarm.ui.screens.WindowScreen
import com.dawnlight.smartalarm.ui.theme.DawnlightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.rescheduleAll(this)
        setContent { DawnlightTheme { DawnlightNavigation() } }
    }
}

private object Routes {
    const val HOME = "home"
    const val EDIT = "edit"
    const val TIME = "time"
    const val WINDOW = "window"
    const val DAYS = "days"
    const val REPORT = "report"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions"
    const val SCIENCE = "science"
}

@Composable
private fun DawnlightNavigation() {
    val context = LocalContext.current
    val store = remember { AppStore.get(context) }
    val sessions = remember { SessionStore.get(context) }
    val data by store.data.collectAsState()
    val tracking by SleepTrackingService.status.collectAsState()
    val session by sessions.latest.collectAsState()
    val nav = rememberSwipeDismissableNavController()
    val start = rememberSaveable { if (store.current.settings.onboardingDone) Routes.HOME else Routes.PERMISSIONS }
    var draft by remember { mutableStateOf<Alarm?>(null) }

    fun reschedule() = AlarmScheduler.rescheduleAll(context)

    AppScaffold {
        SwipeDismissableNavHost(navController = nav, startDestination = start) {
            composable(Routes.HOME) {
                HomeScreen(
                    data = data,
                    tracking = tracking,
                    onAdd = {
                        draft = Alarm(id = 0, hour = 7, minute = 0)
                        nav.navigate(Routes.EDIT)
                    },
                    onEdit = {
                        draft = it
                        nav.navigate(Routes.EDIT)
                    },
                    onToggle = { alarm, on ->
                        store.updateAlarm(alarm.id) { it.copy(enabled = on) }
                        reschedule()
                    },
                    onSleepToggle = {
                        if (tracking.running) SleepTrackingService.stop(context)
                        else SleepTrackingService.start(context, manual = true)
                    },
                    onReport = { nav.navigate(Routes.REPORT) },
                    onSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.EDIT) {
                val d = draft ?: return@composable
                EditAlarmScreen(
                    alarm = d,
                    isNew = d.id == 0,
                    onChange = { draft = it },
                    onPickTime = { nav.navigate(Routes.TIME) },
                    onPickWindow = { nav.navigate(Routes.WINDOW) },
                    onPickDays = { nav.navigate(Routes.DAYS) },
                    onSave = {
                        val old = store.alarm(d.id)
                        val timingChanged = old == null || old.hour != d.hour || old.minute != d.minute ||
                            old.windowMinutes != d.windowMinutes || old.windowMode != d.windowMode || old.days != d.days
                        store.upsert(d.copy(enabled = true, handledUntil = if (timingChanged) 0L else d.handledUntil))
                        reschedule()
                        nav.popBackStack()
                    },
                    onDelete = {
                        AlarmScheduler.cancel(context, d.id)
                        store.delete(d.id)
                        reschedule()
                        nav.popBackStack()
                    },
                )
            }
            composable(Routes.TIME) {
                val d = draft ?: return@composable
                TimePickerScreen(d) { t ->
                    draft = d.copy(hour = t.hour, minute = t.minute)
                    nav.popBackStack()
                }
            }
            composable(Routes.WINDOW) {
                val d = draft ?: return@composable
                WindowScreen(d, onChange = { draft = it }, onDone = { nav.popBackStack() })
            }
            composable(Routes.DAYS) {
                val d = draft ?: return@composable
                DaysScreen(d, onChange = { draft = it }, onDone = { nav.popBackStack() })
            }
            composable(Routes.REPORT) { ReportScreen(session) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = data.settings,
                    onChange = { s ->
                        store.updateSettings { s }
                        reschedule()
                    },
                    onTestAlarm = { AlarmRingService.start(context, -1, WakeReason.TEST, SleepStage.LIGHT, null) },
                    onPermissions = { nav.navigate(Routes.PERMISSIONS) },
                    onScience = { nav.navigate(Routes.SCIENCE) },
                )
            }
            composable(Routes.PERMISSIONS) {
                PermissionScreen(onContinue = {
                    store.updateSettings { it.copy(onboardingDone = true) }
                    if (!nav.popBackStack()) {
                        nav.navigate(Routes.HOME) { popUpTo(Routes.PERMISSIONS) { inclusive = true } }
                    }
                })
            }
            composable(Routes.SCIENCE) { ScienceScreen() }
        }
    }
}
