package kz.utebayev.offlineassistant.core.voice

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import kz.utebayev.offlineassistant.core.R

private fun listenIntent(ctx: Context) = Intent(ctx, ListenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
private fun listenPending(ctx: Context, code: Int) =
    PendingIntent.getActivity(ctx, code, listenIntent(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** Quick Settings tile "Dos 🎤": opens the listening overlay. */
class ListenTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = kz.utebayev.offlineassistant.core.android.AppLang.context(this@ListenTileService).getString(R.string.tile_label); updateTile() }
    }
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(listenPending(this, 11))
        // Pre-Android 14 only: the PendingIntent overload does not exist there. Lint cannot see the version check on the else branch.
        else @SuppressLint("StartActivityAndCollapseDeprecated") @Suppress("DEPRECATION") startActivityAndCollapse(listenIntent(this))
    }
}

/** Home-screen widget: one 🎤 button that opens the listening overlay. */
class ListenWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_listen)
            v.setOnClickPendingIntent(R.id.widget_button, listenPending(ctx, 12))
            mgr.updateAppWidget(id, v)
        }
    }
}
