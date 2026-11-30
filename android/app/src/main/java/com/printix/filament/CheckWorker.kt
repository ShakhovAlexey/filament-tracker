package com.printix.filament

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Раз в несколько часов: скачать свежие цены и прислать уведомления. */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ok = Repo.download(applicationContext, "latest.json") and
            Repo.download(applicationContext, "changes.json")
        Repo.download(applicationContext, "history.json")
        if (!ok) return Result.retry()
        Alerts.check(applicationContext)
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<CheckWorker>(4, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("check", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

object Alerts {
    private const val CHANNEL = "prices"

    /** Сравнивает свежие данные со «Слежу», правилами и большими скидками. */
    fun check(ctx: Context) {
        val latest = Repo.latest(ctx) ?: return
        val byId = latest.items.associateBy { it.id }
        val prefs = Prefs(ctx)
        val msgs = mutableListOf<Pair<String, Item>>()

        // 1. Конкретные катушки
        prefs.watches = prefs.watches.map { w ->
            val it = byId[w.id] ?: return@map w
            val last = w.lastPrice
            when {
                w.target != null && it.price <= w.target && (last == null || last > w.target) ->
                    msgs += "Цена дошла до цели: ${fmt(it.price)} ₪" to it
                w.target == null && last != null && it.price < last ->
                    msgs += "Подешевело: ${fmt(last)} → ${fmt(it.price)} ₪" to it
            }
            if (w.lastStock == false && it.in_stock == true) msgs += "Снова в наличии" to it
            w.copy(lastPrice = it.price, lastStock = it.in_stock)
        }

        // 2. Правила («белый PETG дешевле 80 ₪/кг»)
        prefs.rules = prefs.rules.map { r ->
            val found = latest.items.filter { r.matches(it) }
            val fresh = found.filter { it.id !in r.notified }
            fresh.minByOrNull { it.perKg }?.let { msgs += "${r.label}: ${fmt(it.perKg)} ₪/кг" to it }
            r.copy(notified = found.map { it.id })
        }

        // 3. Общие большие скидки (≥15%) — один раз на каждый сбор
        val ch = Repo.changes(ctx)
        if (prefs.bigDropAlerts && ch != null && ch.time != prefs.lastChangesTime) {
            val big = ch.changes.filter { it.type == "price_drop" && it.big }.mapNotNull { c -> byId[c.id]?.let { c to it } }
            if (big.size in 1..3) big.forEach { (c, it) -> msgs += "−${c.drop_pct?.toInt()}%: ${fmt(c.old ?: 0.0)} → ${fmt(c.price)} ₪" to it }
            else if (big.size > 3) msgs += "Подешевело ${big.size} катушек на 15% и больше" to big.first().second
            prefs.lastChangesTime = ch.time
        }

        msgs.take(8).forEachIndexed { n, (text, item) -> notify(ctx, n, item, text, msgs.size > 3 && text.startsWith("Подешевело ") && text.contains("катушек")) }
    }

    private fun notify(ctx: Context, n: Int, item: Item, text: String, openApp: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Цены на филамент", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = if (openApp || item.url == null) Intent(ctx, MainActivity::class.java)
        else Intent(Intent.ACTION_VIEW, Uri.parse(item.url))
        val pi = PendingIntent.getActivity(ctx, n, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = "${item.shortName} · ${Colors.ru(item.color)} · ${item.store_name}"
        val notif = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(if (openApp) "Скидки на филамент" else title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify((item.id.hashCode() + n), notif)
    }
}
