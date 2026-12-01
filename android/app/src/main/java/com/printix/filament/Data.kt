package com.printix.filament

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.booleanOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ---------- Модель данных (то, что пишет сборщик в data/*.json) ----------

@Serializable
data class Item(
    val id: String,
    val store: String,
    val store_name: String,
    val title: String,
    val url: String? = null,
    val brand: String = "",
    val material: String = "",
    val finishes: List<String> = emptyList(),
    val color: String = "other",
    val color_ru: String = "",
    val weight_kg: Double = 1.0,
    val price: Double,
    val regular_price: Double? = null,
    val price_per_kg: Double? = null,
    val in_stock: Boolean? = null,
) {
    val perKg: Double get() = price_per_kg ?: price
    val discountPct: Int?
        get() = regular_price?.takeIf { it > price }?.let { ((it - price) / it * 100).toInt() }
    /** Короткое имя: бренд + материал + вариант */
    val shortName: String
        get() = listOf(brand.takeIf { it != "Other" }, material.takeIf { it != "Other" },
            finishes.firstOrNull { it != "Plus" && it != "Basic" })
            .filterNotNull().joinToString(" ").ifBlank { title.take(40) }
}

@Serializable
data class StoreStatus(
    val name: String, val ok: Boolean, val count: Int = 0, val time: String? = null,
    val free_shipping_from: Double? = null, val shipping_note: String? = null,
) {
    val shippingShort: String get() = free_shipping_from?.let { "бесплатная доставка от ${fmt(it)} ₪" } ?: (shipping_note ?: "")
}

/** Та же катушка в других магазинах: бренд, материал, отделка, цвет и вес совпадают. */
fun sameSpool(a: Item, all: List<Item>): List<Item> {
    if (a.brand.isBlank() || a.color == "other" || a.color == "multi") return emptyList()
    val f = a.finishes.toSet()
    return all.filter {
        it.store != a.store && it.brand.equals(a.brand, true) && it.material == a.material &&
            it.finishes.toSet() == f && it.color == a.color && kotlin.math.abs(it.weight_kg - a.weight_kg) < 0.01
    }.groupBy { it.store }.map { (_, v) -> v.minBy { it.price } }.sortedBy { it.price }
}

@Serializable
data class Latest(val generated_at: String, val stores: Map<String, StoreStatus> = emptyMap(), val items: List<Item> = emptyList())

@Serializable
data class Change(
    val type: String, val id: String, val price: Double,
    val old: Double? = null, val drop_pct: Double? = null, val big: Boolean = false,
)

@Serializable
data class Changes(val time: String = "", val changes: List<Change> = emptyList())

/** Точка истории: [дата, цена, наличие] */
data class HistPoint(val date: String, val price: Double, val inStock: Boolean?)

// ---------- Загрузка с GitHub ----------

object Repo {
    private const val OWNER_REPO = "ShakhovAlexey/filament-tracker"
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private fun get(url: String, token: String?): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 60000
        if (!token.isNullOrBlank()) {
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/vnd.github.raw")
        }
        return try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
        } finally { c.disconnect() }
    }

    /** Скачивает файл из data/: сначала как из открытого репозитория, потом через API с токеном. */
    suspend fun download(ctx: Context, name: String): Boolean = withContext(Dispatchers.IO) {
        val token = Prefs(ctx).token
        val text = runCatching { get("https://raw.githubusercontent.com/$OWNER_REPO/main/data/$name", null) }.getOrNull()
            ?: if (!token.isNullOrBlank()) runCatching {
                get("https://api.github.com/repos/$OWNER_REPO/contents/data/$name", token)
            }.getOrNull() else null
        if (text != null) { File(ctx.filesDir, name).writeText(text); true } else false
    }

    fun cached(ctx: Context, name: String): String? = File(ctx.filesDir, name).takeIf { it.exists() }?.readText()

    fun latest(ctx: Context): Latest? = cached(ctx, "latest.json")?.let { runCatching { json.decodeFromString<Latest>(it) }.getOrNull() }
    fun changes(ctx: Context): Changes? = cached(ctx, "changes.json")?.let { runCatching { json.decodeFromString<Changes>(it) }.getOrNull() }

    fun history(ctx: Context, id: String): List<HistPoint> {
        val text = cached(ctx, "history.json") ?: return emptyList()
        return runCatching {
            val obj = json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject ?: return emptyList()
            (obj[id] as? JsonArray)?.mapNotNull { p: JsonElement ->
                val a = p as? JsonArray ?: return@mapNotNull null
                HistPoint(a[0].jsonPrimitive.content, a[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null,
                    a.getOrNull(2)?.jsonPrimitive?.booleanOrNull)
            } ?: emptyList()
        }.getOrDefault(emptyList())
    }
}

// ---------- Настройки и избранное ----------

/** Слежу за конкретной катушкой; target = уведомить, когда цена ≤ target (null = при любом снижении). */
@Serializable
data class Watch(val id: String, val target: Double? = null, val lastPrice: Double? = null, val lastStock: Boolean? = null)

/** Правило: материал + цвет (null = любой), цена за кг не выше maxPerKg. */
@Serializable
data class Rule(val material: String?, val color: String?, val maxPerKg: Double, val notified: List<String> = emptyList()) {
    fun matches(i: Item) = (material == null || i.material == material) && (color == null || i.color == color) &&
        i.perKg <= maxPerKg && i.in_stock != false
    val label: String get() = listOfNotNull(material ?: "Любой материал", color?.let { Colors.ru(it) }).joinToString(" · ") +
        " дешевле ${fmt(maxPerKg)} ₪/кг"
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("filament", Context.MODE_PRIVATE)
    private val json = Repo.json

    var token: String?
        get() = sp.getString("token", null)
        set(v) = sp.edit().putString("token", v?.trim()).apply()

    var bigDropAlerts: Boolean
        get() = sp.getBoolean("big_drops", true)
        set(v) = sp.edit().putBoolean("big_drops", v).apply()

    var lastChangesTime: String
        get() = sp.getString("changes_time", "") ?: ""
        set(v) = sp.edit().putString("changes_time", v).apply()

    var watches: List<Watch>
        get() = sp.getString("watches", null)?.let { runCatching { json.decodeFromString<List<Watch>>(it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("watches", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Watch.serializer()), v)).apply()

    var rules: List<Rule>
        get() = sp.getString("rules", null)?.let { runCatching { json.decodeFromString<List<Rule>>(it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("rules", json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Rule.serializer()), v)).apply()
}

fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)
