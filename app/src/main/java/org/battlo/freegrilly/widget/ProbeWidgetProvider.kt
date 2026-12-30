package org.battlo.freegrilly.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.battlo.freegrilly.FreeGrillyApp

class ProbeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, ids, force = false)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        update(context, intArrayOf(appWidgetId), force = true)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        widgets(context).forget(ids)
    }

    override fun onDisabled(context: Context) {
        widgets(context).stop()
    }

    private fun update(context: Context, ids: IntArray, force: Boolean) {
        val widgets = widgets(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    widgets.start()
                    widgets.refresh(ids, force)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun widgets(context: Context) = (context.applicationContext as FreeGrillyApp).probeWidgets
}
