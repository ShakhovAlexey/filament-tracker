package com.printix.filament

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ---------- Цвета оформления (вариант B) ----------
val Ink = Color(0xFF14161B)
val Muted = Color(0xFF5B6170)
val Ground = Color(0xFFF3F4F7)
val Card = Color.White
val Sale = Color(0xFFC2410C)
val InStock = Color(0xFF15803D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        CheckWorker.schedule(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Ink, background = Ground, surface = Card)) {
                App()
            }
        }
    }
}

enum class Tab(val label: String) { Catalog("Каталог"), Watch("Слежу"), Deals("Скидки") }

@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var latest by remember { mutableStateOf(Repo.latest(ctx)) }
    var changes by remember { mutableStateOf(Repo.changes(ctx)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(Tab.Catalog) }
    var opened by remember { mutableStateOf<Item?>(null) }
    var prefsVersion by remember { mutableIntStateOf(0) } // перерисовать после изменения «Слежу»

    fun refresh() = scope.launch {
        loading = true; error = null
        val ok = Repo.download(ctx, "latest.json")
        Repo.download(ctx, "changes.json"); Repo.download(ctx, "history.json")
        if (ok) { latest = Repo.latest(ctx); changes = Repo.changes(ctx); Alerts.check(ctx); prefsVersion++ }
        else error = "Не удалось скачать цены. Проверьте интернет или ключ доступа во вкладке «Слежу»."
        loading = false
    }
    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        containerColor = Ground,
        bottomBar = {
            NavigationBar(containerColor = Card) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            Icon(when (t) { Tab.Catalog -> Icons.Filled.Home; Tab.Watch -> Icons.Filled.Notifications; Tab.Deals -> Icons.Filled.Star }, null)
                        },
                        label = { Text(t.label, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = Ink, selectedTextColor = Ink,
                            indicatorColor = Ground, unselectedIconColor = Muted, unselectedTextColor = Muted),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val items = latest?.items ?: emptyList()
            when {
                latest == null && loading -> Center { CircularProgressIndicator(color = Ink) }
                latest == null -> Center { Text(error ?: "Нет данных", color = Muted, modifier = Modifier.padding(24.dp)) }
                else -> key(prefsVersion) {
                    when (tab) {
                        Tab.Catalog -> CatalogScreen(items, latest!!, loading, error, ::refresh, { opened = it }) { prefsVersion++ }
                        Tab.Watch -> WatchScreen(items, latest!!, { opened = it }) { prefsVersion++ }
                        Tab.Deals -> DealsScreen(items, changes) { opened = it }
                    }
                }
            }
        }
    }
    opened?.let { ItemSheet(it, latest, onOpen = { o -> opened = o }, onClose = { opened = null }) { prefsVersion++ } }
}

@Composable
fun Center(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

// ---------- Каталог ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    all: List<Item>, latest: Latest, loading: Boolean, error: String?,
    onRefresh: () -> Unit, onOpen: (Item) -> Unit, onPrefs: () -> Unit,
) {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var material by rememberSaveable { mutableStateOf<String?>("PETG") }
    var color by rememberSaveable { mutableStateOf<String?>(null) }
    var store by rememberSaveable { mutableStateOf<String?>(null) }
    var onlyStock by rememberSaveable { mutableStateOf(true) }
    var showColors by rememberSaveable { mutableStateOf(false) }
    var ruleDialog by remember { mutableStateOf(false) }

    val materials = remember(all) { all.groupingBy { it.material }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.filter { it != "Other" } }
    val stores = remember(latest) { latest.stores.map { it.key to it.value.name } }
    val shown = remember(all, query, material, color, store, onlyStock) {
        val q = query.trim().lowercase()
        all.asSequence()
            .filter { material == null || it.material == material }
            .filter { color == null || it.color == color }
            .filter { store == null || it.store == store }
            .filter { !onlyStock || it.in_stock != false }
            .filter { q.isEmpty() || q.split(" ").all { w -> "${it.title} ${it.brand} ${it.store_name} ${Colors.ru(it.color)} ${it.material}".lowercase().contains(w) } }
            .sortedBy { it.perKg }
            .toList()
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(2) }) {
            Column(Modifier.background(Card, RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Printix Lab", fontSize = 13.sp, color = Muted, fontWeight = FontWeight.SemiBold)
                        Text("Где купить филамент", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Ink)
                    else IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Обновить", tint = Ink) }
                }
                TextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Например: eSUN белый") },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Muted) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Очистить") } },
                    shape = RoundedCornerShape(14.dp),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Ground, unfocusedContainerColor = Ground,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Pill("Все", material == null) { material = null } }
                    items(materials) { m -> Pill(m, material == m) { material = if (material == m) null else m } }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Pill(color?.let { "Цвет: ${Colors.ru(it)}" } ?: "Цвет ▾", color != null || showColors) { showColors = !showColors } }
                    item { Pill("В наличии", onlyStock) { onlyStock = !onlyStock } }
                    items(stores) { (code, name) -> Pill(name, store == code) { store = if (store == code) null else code } }
                }
                if (showColors) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        item {
                            Box(Modifier.size(34.dp).clip(CircleShape).background(Ground).clickable { color = null }, contentAlignment = Alignment.Center) {
                                Text("все", fontSize = 10.sp, color = Ink)
                            }
                        }
                        items(Colors.all.map { it.first }) { c -> Swatch(c, 34.dp, selected = color == c) { color = if (color == c) null else c; showColors = false } }
                    }
                }
                error?.let { Text(it, color = Sale, fontSize = 12.sp) }
            }
        }
        item(span = { GridItemSpan(2) }) {
            val title = listOfNotNull(color?.let { Colors.ru(it).replaceFirstChar(Char::titlecase) }, material).joinToString(" ").ifEmpty { "Все катушки" }
            Row(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$title — ${shown.size} шт.", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
                Text("дешевле за кг ↑", fontSize = 12.sp, color = Muted)
            }
        }
        item(span = { GridItemSpan(2) }) {
            val rule = Prefs(ctx).rules.firstOrNull { it.material == material && it.color == color }
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(Ink, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Notifications, null, tint = Color(0xFFFDBA74))
                Text(rule?.let { "Сообщу, если появится дешевле ${fmt(it.maxPerKg)} ₪/кг" } ?: "Сообщить, когда подешевеет?",
                    color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { ruleDialog = true }, colors = ButtonDefaults.textButtonColors(containerColor = Color.White, contentColor = Ink),
                    shape = RoundedCornerShape(12.dp)) { Text(if (rule != null) "Изменить" else "Настроить", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            }
        }
        val cheapest = shown.firstOrNull()?.id
        itemsIndexed(shown.take(400), key = { _, it -> it.id }) { i, it ->
            Box(Modifier.padding(start = if (i % 2 == 0) 16.dp else 0.dp, end = if (i % 2 == 1) 16.dp else 0.dp)) {
                ItemCard(it, cheapest = it.id == cheapest) { onOpen(it) }
            }
        }
        if (shown.isEmpty()) item(span = { GridItemSpan(2) }) {
            Text("Ничего не нашлось. Попробуйте убрать фильтры.", color = Muted, modifier = Modifier.padding(24.dp))
        }
        if (shown.size > 400) item(span = { GridItemSpan(2) }) {
            Text("Показаны 400 самых дешёвых. Уточните поиск.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
        }
    }

    if (ruleDialog) {
        val existing = Prefs(ctx).rules.firstOrNull { it.material == material && it.color == color }
        val suggest = shown.firstOrNull()?.perKg?.let { (it * 0.9).toInt().toDouble() } ?: 80.0
        PriceDialog(
            title = listOfNotNull(material ?: "Любой материал", color?.let { Colors.ru(it) }).joinToString(" · "),
            text = "Сообщить, когда появится катушка дешевле, ₪ за кг:",
            initial = existing?.maxPerKg ?: suggest,
            onDelete = existing?.let { { Prefs(ctx).rules = Prefs(ctx).rules - it; ruleDialog = false; onPrefs() } },
            onDismiss = { ruleDialog = false },
        ) { v ->
            val p = Prefs(ctx)
            // уже подходящие катушки не присылаем — только новые
            val now = all.filter { Rule(material, color, v).matches(it) }.map { it.id }
            p.rules = p.rules.filterNot { it.material == material && it.color == color } + Rule(material, color, v, now)
            ruleDialog = false; onPrefs()
        }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (selected) Ink else Ground)
        .clickable(onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) Color.White else Ink, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
    }
}

@Composable
fun Swatch(code: String, size: androidx.compose.ui.unit.Dp, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    var m = Modifier.size(size).clip(CircleShape).background(Colors.brush(code))
    if (Colors.needsBorder(code)) m = m.border(1.dp, Color(0xFFCFCFCA), CircleShape)
    if (selected) m = Modifier.border(2.dp, Ink, CircleShape).padding(3.dp).then(m)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m)
}

@Composable
fun ItemCard(it: Item, cheapest: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(64.dp).background(Colors.brush(it.color)).padding(8.dp), contentAlignment = Alignment.TopEnd) {
            val badge = it.discountPct?.takeIf { d -> d >= 3 }?.let { d -> "−$d%" to Sale } ?: if (cheapest) "Дешевле всех" to Ink else null
            badge?.let { (t, c) -> Text(t, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(c, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) }
        }
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${fmt(it.price)} ₪", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                it.regular_price?.takeIf { r -> r > it.price }?.let { r ->
                    Text(" ${fmt(r)}", fontSize = 12.sp, color = Muted, textDecoration = TextDecoration.LineThrough, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
            Text(it.shortName, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${Colors.ru(it.color)} · ${it.store_name}", fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (it.weight_kg != 1.0) "${fmt(it.weight_kg)} кг · ${fmt(it.perKg)} ₪/кг" else "1 кг", fontSize = 12.sp, color = Muted)
            Text(when (it.in_stock) { true -> "в наличии"; false -> "нет в наличии"; null -> "наличие ?" },
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = when (it.in_stock) { true -> InStock; false -> Sale; null -> Muted })
        }
    }
}

// ---------- Карточка катушки ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemSheet(item: Item, latest: Latest?, onOpen: (Item) -> Unit, onClose: () -> Unit, onPrefs: () -> Unit) {
    val ctx = LocalContext.current
    var watch by remember { mutableStateOf(Prefs(ctx).watches.firstOrNull { it.id == item.id }) }
    var targetDialog by remember { mutableStateOf(false) }
    val history = remember(item.id) { Repo.history(ctx, item.id) }
    val others = remember(item.id, latest) { sameSpool(item, latest?.items ?: emptyList()) }
    fun ship(code: String) = latest?.stores?.get(code)?.shippingShort.orEmpty()

    fun save(w: Watch?) {
        val p = Prefs(ctx)
        p.watches = p.watches.filterNot { it.id == item.id } + listOfNotNull(w)
        watch = w; onPrefs()
    }

    ModalBottomSheet(onDismissRequest = onClose, containerColor = Card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Swatch(item.color, 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(item.shortName, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    Text("${Colors.ru(item.color)} · ${item.store_name} · ${fmt(item.weight_kg)} кг", color = Muted, fontSize = 13.sp)
                }
            }
            Text(item.title, color = Muted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${fmt(item.price)} ₪", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                item.regular_price?.takeIf { it > item.price }?.let {
                    Text("${fmt(it)} ₪", color = Muted, textDecoration = TextDecoration.LineThrough, modifier = Modifier.padding(bottom = 6.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("${fmt(item.perKg)} ₪/кг", color = Muted, modifier = Modifier.padding(bottom = 6.dp))
            }
            Text(when (item.in_stock) { true -> "В наличии"; false -> "Нет в наличии"; null -> "Магазин не показывает наличие в каталоге" },
                color = when (item.in_stock) { true -> InStock; false -> Sale; null -> Muted }, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            ship(item.store).takeIf { it.isNotBlank() }?.let { Text("🚚 ${item.store_name}: $it", color = Muted, fontSize = 13.sp) }
            if (history.size >= 2) PriceChart(history)
            else Text("История цены появится после нескольких обновлений.", color = Muted, fontSize = 12.sp)

            Button(onClick = { item.url?.let { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } },
                modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink)) {
                Icon(Icons.Filled.ShoppingCart, null); Spacer(Modifier.width(8.dp)); Text("Открыть в ${item.store_name}", fontWeight = FontWeight.Bold)
            }
            if (others.isNotEmpty()) {
                Text("Эта же катушка в других магазинах", fontWeight = FontWeight.Bold, color = Ink)
                others.forEach { o ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ground).clickable { onOpen(o) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(o.store_name, fontWeight = FontWeight.SemiBold, color = Ink)
                            val st = when (o.in_stock) { true -> "в наличии"; false -> "нет в наличии"; null -> "" }
                            Text(listOf(st, ship(o.store)).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 12.sp, color = Muted)
                        }
                        val d = o.price - item.price
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${fmt(o.price)} ₪", fontWeight = FontWeight.ExtraBold, color = if (d < 0) InStock else Ink)
                            if (d != 0.0) Text((if (d < 0) "дешевле на " else "дороже на ") + "${fmt(kotlin.math.abs(d))} ₪", fontSize = 11.sp, color = if (d < 0) InStock else Muted)
                        }
                    }
                }
            }
            if (watch == null) {
                OutlinedButton(onClick = { save(Watch(item.id, null, item.price, item.in_stock)) },
                    modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Filled.Notifications, null, tint = Ink); Spacer(Modifier.width(8.dp))
                    Text("Следить за ценой", color = Ink, fontWeight = FontWeight.Bold)
                }
            } else {
                Row(Modifier.fillMaxWidth().background(Ground, RoundedCornerShape(14.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Слежу за этой катушкой", fontWeight = FontWeight.Bold, color = Ink)
                        Text(watch!!.target?.let { "Сообщу, когда цена будет ${fmt(it)} ₪ или ниже" } ?: "Сообщу о любом снижении цены",
                            fontSize = 12.sp, color = Muted)
                    }
                    TextButton(onClick = { targetDialog = true }) { Text("Цель", color = Ink) }
                    IconButton(onClick = { save(null) }) { Icon(Icons.Filled.Delete, "Не следить", tint = Muted) }
                }
            }
        }
    }
    if (targetDialog) PriceDialog(
        title = item.shortName, text = "Сообщить, когда цена будет не выше, ₪:",
        initial = watch?.target ?: (item.price * 0.9).toInt().toDouble(),
        onDelete = { save(watch?.copy(target = null)); targetDialog = false }, deleteLabel = "Любое снижение",
        onDismiss = { targetDialog = false },
    ) { v -> save(watch?.copy(target = v)); targetDialog = false }
}

@Composable
fun PriceChart(h: List<HistPoint>) {
    val min = h.minOf { it.price }; val max = h.maxOf { it.price }
    Column {
        Text("Цена: от ${fmt(min)} до ${fmt(max)} ₪ · ${h.first().date} — ${h.last().date}", fontSize = 12.sp, color = Muted)
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(80.dp).padding(top = 6.dp)) {
            val span = (max - min).takeIf { it > 0 } ?: 1.0
            val pts = h.mapIndexed { i, p ->
                androidx.compose.ui.geometry.Offset(size.width * i / (h.size - 1), (size.height * (1 - (p.price - min) / span)).toFloat())
            }
            for (i in 1 until pts.size) {
                drawLine(Ink, androidx.compose.ui.geometry.Offset(pts[i].x, pts[i - 1].y), pts[i], strokeWidth = 4f)
                drawLine(Ink, pts[i - 1], androidx.compose.ui.geometry.Offset(pts[i].x, pts[i - 1].y), strokeWidth = 4f)
            }
            pts.forEach { drawCircle(Ink, 6f, it) }
        }
    }
}

@Composable
fun PriceDialog(
    title: String, text: String, initial: Double, onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null, deleteLabel: String = "Удалить", onSave: (Double) -> Unit,
) {
    var value by remember { mutableStateOf(fmt(initial)) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Card,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, color = Muted)
                OutlinedTextField(value, { value = it.replace(',', '.') }, singleLine = true, suffix = { Text("₪") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = { TextButton(onClick = { value.toDoubleOrNull()?.let(onSave) }) { Text("Сохранить", color = Ink, fontWeight = FontWeight.Bold) } },
        dismissButton = {
            Row {
                onDelete?.let { TextButton(onClick = it) { Text(deleteLabel, color = Sale) } }
                TextButton(onClick = onDismiss) { Text("Отмена", color = Muted) }
            }
        },
    )
}

// ---------- Слежу ----------

@Composable
fun WatchScreen(all: List<Item>, latest: Latest, onOpen: (Item) -> Unit, onPrefs: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = Prefs(ctx)
    val byId = remember(all) { all.associateBy { it.id } }
    var big by remember { mutableStateOf(prefs.bigDropAlerts) }
    var token by remember { mutableStateOf(prefs.token ?: "") }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Слежу", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Ink) }
        item { Section("Катушки") }
        val ws = prefs.watches
        if (ws.isEmpty()) item { Hint("Откройте катушку в каталоге и нажмите «Следить за ценой».") }
        items(ws) { w ->
            val it = byId[w.id]
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).clickable { it?.let(onOpen) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Swatch(it?.color ?: "other", 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(it?.shortName ?: "Пропала из магазина", fontWeight = FontWeight.Bold, color = Ink)
                    Text(listOfNotNull(it?.store_name, w.target?.let { t -> "цель ${fmt(t)} ₪" } ?: "любое снижение").joinToString(" · "), fontSize = 12.sp, color = Muted)
                }
                Text(it?.let { "${fmt(it.price)} ₪" } ?: "—", fontWeight = FontWeight.ExtraBold, color = Ink)
                IconButton(onClick = { prefs.watches = prefs.watches - w; onPrefs() }) { Icon(Icons.Filled.Delete, "Удалить", tint = Muted) }
            }
        }
        item { Section("Правила") }
        val rs = prefs.rules
        if (rs.isEmpty()) item { Hint("В каталоге выберите материал и цвет и нажмите «Настроить» на тёмной плашке.") }
        items(rs) { r ->
            val best = all.filter { r.matches(it) }.minByOrNull { it.perKg }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.label, fontWeight = FontWeight.Bold, color = Ink)
                    Text(best?.let { "Сейчас: ${it.shortName}, ${it.store_name} — ${fmt(it.perKg)} ₪/кг" } ?: "Сейчас подходящих нет", fontSize = 12.sp, color = Muted)
                }
                IconButton(onClick = { prefs.rules = prefs.rules - r; onPrefs() }) { Icon(Icons.Filled.Delete, "Удалить", tint = Muted) }
            }
        }
        item { Section("Настройки") }
        item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Большие скидки", fontWeight = FontWeight.Bold, color = Ink)
                    Text("Сообщать, когда любая катушка дешевеет на 15% и больше", fontSize = 12.sp, color = Muted)
                }
                Switch(big, { big = it; prefs.bigDropAlerts = it }, colors = SwitchDefaults.colors(checkedTrackColor = Ink))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ключ доступа GitHub", fontWeight = FontWeight.Bold, color = Ink)
                Text("Нужен, только если репозиторий с ценами закрытый.", fontSize = 12.sp, color = Muted)
                OutlinedTextField(token, { token = it; prefs.token = it }, singleLine = true, placeholder = { Text("github_pat_…") }, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Магазины", fontWeight = FontWeight.Bold, color = Ink)
                Text("Обновлено: ${latest.generated_at.take(16).replace('T', ' ')} UTC", fontSize = 12.sp, color = Muted)
                latest.stores.values.forEach { s ->
                    Text("${if (s.ok) "✓" else "✗"} ${s.name} — ${s.count} катушек" + if (!s.ok) " (старые данные)" else "",
                        fontSize = 13.sp, color = if (s.ok) Ink else Sale)
                    if (s.shippingShort.isNotBlank()) Text("   🚚 ${s.shippingShort}", fontSize = 12.sp, color = Muted)
                }
            }
        }
    }
}

@Composable fun Section(t: String) = Text(t, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.padding(top = 8.dp))
@Composable fun Hint(t: String) = Text(t, fontSize = 13.sp, color = Muted, modifier = Modifier.fillMaxWidth().background(Card, RoundedCornerShape(16.dp)).padding(14.dp))

// ---------- Скидки ----------

@Composable
fun DealsScreen(all: List<Item>, changes: Changes?, onOpen: (Item) -> Unit) {
    val byId = remember(all) { all.associateBy { it.id } }
    val drops = remember(changes, all) {
        changes?.changes.orEmpty().filter { it.type == "price_drop" || it.type == "back_in_stock" }
            .mapNotNull { c -> byId[c.id]?.let { c to it } }.sortedByDescending { it.first.drop_pct ?: 0.0 }
    }
    val sales = remember(all) { all.filter { (it.discountPct ?: 0) >= 10 && it.in_stock != false }.sortedByDescending { it.discountPct } }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Скидки", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Ink) }
        item { Section("Изменилось с прошлого обновления") }
        if (drops.isEmpty()) item { Hint("Пока без изменений. Цены обновляются несколько раз в день.") }
        items(drops) { (c, it) ->
            DealRow(it, if (c.type == "back_in_stock") "снова в наличии" else "${fmt(c.old ?: 0.0)} → ${fmt(c.price)} ₪ (−${c.drop_pct?.toInt()}%)", onOpen)
        }
        item { Section("Сейчас со скидкой в магазинах · ${sales.size}") }
        items(sales.take(200)) { it -> DealRow(it, "−${it.discountPct}% · было ${fmt(it.regular_price ?: 0.0)} ₪", onOpen) }
    }
}

@Composable
fun DealRow(it: Item, note: String, onOpen: (Item) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).clickable { onOpen(it) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Swatch(it.color, 36.dp)
        Column(Modifier.weight(1f)) {
            Text(it.shortName, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${Colors.ru(it.color)} · ${it.store_name}", fontSize = 12.sp, color = Muted)
            Text(note, fontSize = 12.sp, color = Sale, fontWeight = FontWeight.SemiBold)
        }
        Text("${fmt(it.price)} ₪", fontWeight = FontWeight.ExtraBold, color = Ink)
    }
}
