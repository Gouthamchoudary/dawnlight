package com.dawnlight.smartalarm.tile

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.dawnlight.smartalarm.R
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.data.AppStore
import com.dawnlight.smartalarm.ui.Format
import com.dawnlight.smartalarm.ui.MainActivity
import com.google.common.util.concurrent.ListenableFuture

/** Glanceable tile: the next alarm and its smart window. Tap to open the app. */
class NextAlarmTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val data = AppStore.get(this).current
        val next = AlarmMath.nextOf(data.alarms, System.currentTimeMillis())
        val alarm = next?.let { n -> data.alarms.firstOrNull { it.id == n.alarmId } }

        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(text(getString(R.string.app_name), 13f, SUNRISE))
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(2f)).build())
        if (alarm != null) {
            column.addContent(text(Format.clock(this, alarm.hour, alarm.minute), 40f, TEXT, bold = true))
            column.addContent(text(Format.window(this, alarm), 13f, TEXT_DIM))
            column.addContent(text(Format.days(this, alarm.days), 12f, LAVENDER))
        } else {
            column.addContent(text(getString(R.string.home_none_scheduled), 14f, TEXT_DIM))
        }

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId("open")
                            .setOnClick(
                                ActionBuilders.LaunchAction.Builder()
                                    .setAndroidActivity(
                                        ActionBuilders.AndroidActivity.Builder()
                                            .setPackageName(packageName)
                                            .setClassName(MainActivity::class.java.name)
                                            .build(),
                                    ).build(),
                            ).build(),
                    ).build(),
            )
            .addContent(column.build())
            .build()

        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(15 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
            .build()
        return immediate(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        immediate(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())

    private fun <T : Any> immediate(value: T): ListenableFuture<T> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(value)
            "immediate"
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(2)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build(),
            ).build()

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val SUNRISE = 0xFFFFB37A.toInt()
        private const val LAVENDER = 0xFFB9A8FF.toInt()
        private const val TEXT = 0xFFECEAF6.toInt()
        private const val TEXT_DIM = 0xFFA5A3BF.toInt()
    }
}
