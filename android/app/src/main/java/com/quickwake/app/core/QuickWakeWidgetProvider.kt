package com.quickwake.app.core

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.quickwake.app.R
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun quickWakeText(context: Context) = QuickWakeText(
    context.getSharedPreferences("relax_wol_ui_prefs", Context.MODE_PRIVATE)
        .getString("app_language", "auto")
)

internal class QuickWakeText(language: String?, locale: Locale = Locale.getDefault()) {
    private val english = when (language) {
        "en" -> true
        "zh" -> false
        else -> !locale.language.startsWith("zh", ignoreCase = true)
    }
    val waking = if (english) "Waking..." else "正在唤醒..."
    val saveDevice = if (english) "Save a device first" else "请先保存设备"
    val notConfigured = if (english) "Not configured" else "未配置"
    val tapToWake = if (english) "Tap to wake" else "点击唤醒"

    fun subtitle(target: QuickWakeTarget?): String {
        target ?: return saveDevice
        if (!english) return target.subtitle()
        val route = if (target.mode == WakeMode.DIRECT) "Direct" else target.server?.name ?: "Server"
        return if (target.device.ip.isBlank()) route else "$route · ${target.device.ip}"
    }

    fun success(message: String, name: String? = null): String {
        val count = if (english) packets.matchEntire(message)?.groupValues?.get(1) else null
        val status = if (count == null) message else "Sent $count packet(s)"
        return when {
            name == null -> status
            english -> "$name: $status"
            else -> "$name：$status"
        }
    }

    fun failure(error: Throwable): String {
        val message = error.message?.takeIf { it.isNotBlank() }
        if (!english) return message ?: "唤醒失败"
        return when (message) {
            "请先保存设备" -> saveDevice
            "请先配置服务端" -> "Configure a server first"
            else -> message?.takeUnless { s -> s.any { it in '一'..'鿿' } } ?: "Wake failed"
        }
    }

    private companion object {
        val packets = Regex("已(?:通过服务端)?发送 *([0-9]+) *个魔术包")
    }
}

class QuickWakeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids, null)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WIDGET_WAKE) {
            super.onReceive(context, intent)
            return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val text = quickWakeText(app)
                updateAll(app, text.waking)
                val result = WakeExecutor(LocalStorage(app)).wakeQuickTarget()
                updateAll(app, result.fold({ (name, message) -> text.success(message, name) }, text::failure))
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_WAKE = "com.quickwake.app.ACTION_WIDGET_WAKE"

        fun refreshAll(context: Context) = updateAll(context, null)

        private fun updateAll(context: Context, status: String?) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, QuickWakeWidgetProvider::class.java))
                render(context, manager, ids, status)
            } catch (e: RuntimeException) {
                // A launcher disappearing during an update must not abort the wake.
                Log.w("QuickWakeWidget", "Widget refresh failed", e)
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, status: String?) {
            if (ids.isEmpty()) return
            val target = LocalStorage(context).resolveQuickTarget()
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val wake = Intent(context, QuickWakeWidgetProvider::class.java).setAction(ACTION_WIDGET_WAKE)
            val views = RemoteViews(context.packageName, R.layout.widget_quick_wake)
            views.setTextViewText(R.id.widget_title, target?.device?.name ?: "Relax WoL")
            val text = quickWakeText(context)
            views.setTextViewText(R.id.widget_subtitle, text.subtitle(target))
            views.setTextViewText(R.id.widget_status, status ?: if (target == null) text.notConfigured else text.tapToWake)
            views.setOnClickPendingIntent(R.id.widget_wake_btn, PendingIntent.getBroadcast(context, 0, wake, flags))
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, it, flags))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
