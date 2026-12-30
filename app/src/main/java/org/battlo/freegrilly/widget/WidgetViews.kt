package org.battlo.freegrilly.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import org.battlo.freegrilly.MainActivity
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.ui.components.probeStatusIcon
import java.util.Date

internal class WidgetViews(private val context: Context) {
    private val lastRendered = mutableMapOf<Int, WidgetContent>()

    private val openApp by lazy {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun update(manager: AppWidgetManager, ids: IntArray, content: WidgetContent, force: Boolean = false) {
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val sizes = if (Build.VERSION.SDK_INT >= 31) sizes(options) else emptyList()
            val portrait = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
            val landscape = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, portrait)
            val height = sizes.maxOfOrNull { it.height.toInt() } ?: maxOf(portrait, landscape)
            val visible = content.withRowLimit(widgetRowLimit(height))
            if (!force && lastRendered[id] == visible) continue
            val views = if (Build.VERSION.SDK_INT >= 31 && sizes.isNotEmpty()) {
                RemoteViews(sizes.associateWith { render(content.withRowLimit(widgetRowLimit(it.height.toInt()))) })
            } else {
                val tall = render(content.withRowLimit(widgetRowLimit(portrait)))
                if (widgetRowLimit(portrait) == widgetRowLimit(landscape)) tall
                else RemoteViews(render(content.withRowLimit(widgetRowLimit(landscape))), tall)
            }
            manager.updateAppWidget(id, views)
            lastRendered[id] = visible
        }
    }

    fun forget(ids: IntArray) {
        ids.forEach { lastRendered.remove(it) }
    }

    @Suppress("DEPRECATION")
    private fun sizes(options: Bundle): List<SizeF> =
        options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            ?.distinct()?.takeIf { it.size <= 16 }.orEmpty()

    private fun render(content: WidgetContent): RemoteViews = RemoteViews(context.packageName, R.layout.probe_widget).apply {
        setOnClickPendingIntent(R.id.widget_root, openApp)
        val title = when {
            content.demo && content.status == WidgetStatus.STALE -> R.string.widget_demo_offline
            content.demo -> R.string.widget_demo
            content.status == WidgetStatus.STALE -> R.string.dashboard_offline
            else -> R.string.widget_name
        }
        setTextViewText(R.id.widget_title, context.getString(title))
        val time = content.readingMinute?.let { DateFormat.getTimeFormat(context).format(Date(it * 60_000)) }
        val subtitle = when (content.status) {
            WidgetStatus.NO_DEVICE -> context.getString(R.string.widget_no_device)
            WidgetStatus.NO_CONNECTION -> context.getString(R.string.dashboard_offline)
            WidgetStatus.NO_PROBES -> if (time == null) context.getString(R.string.monitor_no_probes)
                else context.getString(R.string.widget_no_probes_time, time)
            WidgetStatus.LIVE -> time?.let { context.getString(R.string.widget_reading_time, it) }.orEmpty()
            WidgetStatus.STALE -> if (time == null) context.getString(R.string.dashboard_offline)
                else context.getString(R.string.widget_stale_time, time)
        }
        setTextViewText(R.id.widget_subtitle, subtitle)
        removeAllViews(R.id.widget_rows)
        content.rows.forEach { addView(R.id.widget_rows, row(it, content.unitSymbol)) }
    }

    private fun row(row: WidgetRow, unit: String) = RemoteViews(context.packageName, R.layout.probe_widget_row).apply {
        setTextViewText(R.id.widget_probe_name, row.name.ifBlank { context.getString(R.string.probe_slot, row.id) })
        fun degrees(value: Int) = context.getString(R.string.probe_target_preset, value, unit)
        setTextViewText(
            R.id.widget_probe_temperature,
            row.temperature?.let(::degrees) ?: context.getString(R.string.widget_missing_temperature),
        )
        val target = row.target?.let { high ->
            row.minimum?.let { low ->
                val range = context.getString(R.string.probe_range_preset, low, high, unit)
                context.getString(R.string.probe_range_value, range)
            } ?: context.getString(R.string.probe_target_value, degrees(high))
        }
        setViewVisibility(R.id.widget_probe_target, if (target == null) View.GONE else View.VISIBLE)
        setTextViewText(R.id.widget_probe_target, target)
        val label = when (row.status) {
            ProbeStatus.IDLE -> R.string.probe_idle
            ProbeStatus.HEATING -> R.string.probe_heating
            ProbeStatus.ALMOST -> R.string.probe_almost
            ProbeStatus.READY -> R.string.probe_ready
            ProbeStatus.IN_RANGE -> R.string.alarm_in_range
            ProbeStatus.ALARM -> R.string.widget_alarm
            ProbeStatus.OFFLINE -> R.string.probe_offline
        }
        val color = when (row.status) {
            ProbeStatus.IDLE, ProbeStatus.OFFLINE -> R.color.probe_widget_muted
            ProbeStatus.HEATING -> R.color.probe_widget_heating
            ProbeStatus.ALMOST -> R.color.probe_widget_almost
            ProbeStatus.READY, ProbeStatus.IN_RANGE -> R.color.probe_widget_ready
            ProbeStatus.ALARM -> R.color.probe_widget_alarm
        }
        setTextViewText(R.id.widget_probe_status, context.getString(label))
        if (Build.VERSION.SDK_INT >= 31) setColorStateList(R.id.widget_probe_status, "setTextColor", color)
        else setTextColor(R.id.widget_probe_status, context.getColor(color))
        setImageViewResource(R.id.widget_probe_status_icon, probeStatusIcon(row.status))
        if (Build.VERSION.SDK_INT >= 31) setColorStateList(R.id.widget_probe_status_icon, "setImageTintList", color)
        else setInt(R.id.widget_probe_status_icon, "setColorFilter", context.getColor(color))
    }
}
