package com.sonia.etftogo.data

import android.content.Context

/**
 * The real records, opened once per process. The app ([com.sonia.etftogo.AppStore]) and the background 到價提醒 run
 * ([com.sonia.etftogo.reminders.PriceAlertWorker]) share it: two copies of the same file would each save their own
 * view, and a run started before the app opened could save over a trade the person had just recorded. (iPhone has
 * one `PortfolioStore`; its background task runs in the app.) UI tests open their own folder instead.
 */
object ProcessRecords {
    @Volatile private var data: AppData? = null

    fun get(context: Context): AppData = data ?: synchronized(this) {
        data ?: open(context.applicationContext).also { data = it }
    }

    private fun open(app: Context) = AppData(app.filesDir, AppSettings(app),
        closesLoader = { runCatching { MarketCloses(app.assets.open("market-data.json").use { it.readBytes() }) }.getOrNull() })
}
