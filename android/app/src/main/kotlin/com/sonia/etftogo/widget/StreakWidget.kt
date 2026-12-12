package com.sonia.etftogo.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.sonia.etftogo.MainActivity
import com.sonia.etftogo.R
import com.sonia.etftogo.reminders.NotificationRoutes
import com.sonia.etftogo.ui.design.AppSkins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant

/**
 * The 「連續定投」 home-screen widget (iPhone `Widget/StreakWidget.swift`, `WidgetShared/StreakWidgetViews.swift`): the
 * months in a row and, on the wide tile, this month's quests, in the worn 外觀主題's colours. It reads the app's
 * `widget.json` ([StreakWidgetLoad]) and makes no network request. A tap opens the lobby.
 *
 * Two entries in the widget picker, as iPhone's two sizes: 2×2 ([StreakWidgetSmallReceiver], iPhone systemSmall) and
 * 4×2 ([StreakWidgetMediumReceiver], systemMedium). Both are this widget and both can be resized: a tile wide enough
 * shows the quests.
 */
class StreakWidget : GlanceAppWidget() {
    // The exact size, so the big number can shrink on a short tile (iPhone `minimumScaleFactor(0.5)`).
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val now = Instant.now()
        val load = StreakWidgetLoad.load(context.filesDir, now)
        // The next draw: the next Taipei month start, or in 15 minutes for a file that could not be read.
        StreakWidgetRefresh.schedule(context, load.reloadDate(now))
        val snapshot = load.snapshot(now).display(now)
        provideContent {
            val size = LocalSize.current
            StreakTile(StreakWidgetContent.of(snapshot, wide = size.width >= wideWidth, redacted = load.redacted), size.height)
        }
    }

    companion object {
        /** The width from which the tile shows the quests beside the number (iPhone's medium tile). */
        val wideWidth: Dp = 250.dp

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Asks every placed 連續定投 widget to draw again (iPhone `WidgetCenter.reloadAllTimelines`). */
        fun reload(context: Context) {
            val app = context.applicationContext
            scope.launch { runCatching { StreakWidget().updateAll(app) } }
        }

        /** The file the app writes and the widget reads. */
        fun directory(context: Context): File = context.filesDir
    }
}

/** 2×2 in the widget picker (iPhone systemSmall). */
class StreakWidgetSmallReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}

/** 4×2 in the widget picker (iPhone systemMedium). */
class StreakWidgetMediumReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}

/**
 * The widget's next draw without the app (iPhone's timeline entry at the next month start and `.after(reload)`): an
 * inexact alarm, set again on every draw, that asks the widget to draw. Setting it again replaces the last one. A
 * restarted phone draws its widgets again by itself, which sets the alarm again.
 */
class StreakWidgetRefresh : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { runCatching { StreakWidget().updateAll(context.applicationContext) } } finally { done.finish() }
        }
    }

    companion object {
        private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, StreakWidgetRefresh::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun schedule(context: Context, at: Instant) {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            // Inexact: no exact-alarm permission is needed, and a few minutes late at a month start is fine.
            runCatching { alarms.set(AlarmManager.RTC, at.toEpochMilli(), pending(context)) }
        }
    }
}

private fun rgb(value: UInt): Color = Color(0xFF000000.toInt() or value.toInt())

/** The tile: the 外觀主題's page colour with a 6 dp band of its accent along the top (iPhone `StreakWidgetBackground`). */
@Composable
private fun StreakTile(content: StreakWidgetContent, height: Dp) {
    val colors = AppSkins.named(content.skinID).colors
    val page = rgb(colors.page)
    val ink = ColorProvider(rgb(colors.ink))
    val sub = ColorProvider(rgb(colors.sub))
    val context = androidx.glance.LocalContext.current
    // A tap opens the lobby (iPhone `widgetURL(AppURL.lobby)`); MainActivity hands the route to the shell.
    val open = Intent(context, MainActivity::class.java)
        .putExtra(NotificationRoutes.extra, StreakWidgetRoute.lobby)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    var root = GlanceModifier.fillMaxSize().appWidgetBackground().background(page)
        .clickable(actionStartActivity(open))
        .semantics { contentDescription = content.spoken }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) root = root.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    Box(root) {
        Box(GlanceModifier.fillMaxWidth().height(6.dp).background(rgb(colors.accent))) {}
        Box(GlanceModifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 12.dp)) {
            // The number shrinks on a short tile so the four lines still fit.
            val number = if (height >= 150.dp) 56.sp else if (height >= 120.dp) 46.sp else 38.sp
            if (content.wide) Row(GlanceModifier.fillMaxSize()) {
                Hero(content, ink, sub, number, GlanceModifier.width(116.dp))
                Spacer(GlanceModifier.width(16.dp))
                Quests(content, ink, sub, GlanceModifier.defaultWeight())
            } else Hero(content, ink, sub, number, GlanceModifier.fillMaxSize())
        }
    }
}

/** A grey bar where a line would be: the redacted placeholder (iPhone `.redacted(reason: .placeholder)`). */
@Composable
private fun Bar(width: Dp, height: Dp, sub: ColorProvider) {
    Box(GlanceModifier.width(width).height(height).cornerRadius(4.dp).background(sub)) {}
}

/** The big number and the words around it, and after a break the best run (iPhone `StreakSmallView`). */
@Composable
private fun Hero(content: StreakWidgetContent, ink: ColorProvider, sub: ColorProvider, number: TextUnit, modifier: GlanceModifier) {
    val hero = content.hero
    Column(modifier) {
        if (content.redacted) {
            Bar(56.dp, 12.dp, sub)
            Spacer(GlanceModifier.height(10.dp))
            Bar(48.dp, (number.value * 0.75f).dp, sub)
            Spacer(GlanceModifier.height(10.dp))
            Bar(40.dp, 12.dp, sub)
        } else {
        Text(hero.top, style = TextStyle(color = sub, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        Text("${hero.value}", style = TextStyle(color = ink, fontSize = number, fontWeight = FontWeight.Bold), maxLines = 1)
        Text(hero.bottom, style = TextStyle(color = sub, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        hero.record?.let {
            Spacer(GlanceModifier.height(2.dp))
            Text(it, style = TextStyle(color = sub, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
        }
    }
}

/** This month's quests beside the number (iPhone `StreakMediumView`). */
@Composable
private fun Quests(content: StreakWidgetContent, ink: ColorProvider, sub: ColorProvider, modifier: GlanceModifier) {
    Column(modifier) {
        if (content.redacted) {
            Bar(80.dp, 12.dp, sub)
            repeat(3) { Spacer(GlanceModifier.height(10.dp)); Bar(110.dp, 12.dp, sub) }
        } else {
        Text(content.questLine, style = TextStyle(color = sub, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        content.quests.forEach { (title, done) ->
            Spacer(GlanceModifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(if (done) R.drawable.widget_quest_done else R.drawable.widget_quest_open), contentDescription = null,
                    modifier = GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(if (done) ink else sub))
                Spacer(GlanceModifier.width(6.dp))
                Text(title, style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            }
        }
        }
    }
}

/** The route a widget tap asks for (the shell goes back to the lobby). */
object StreakWidgetRoute {
    const val lobby = "lobby"
}
