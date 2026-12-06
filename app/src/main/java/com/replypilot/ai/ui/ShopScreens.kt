package com.replypilot.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.replypilot.ai.data.HistoryEntry
import com.replypilot.ai.data.HistoryRepository
import com.replypilot.ai.data.ListenerStatusRepository
import com.replypilot.ai.data.OrderEntry
import com.replypilot.ai.data.OrdersRepository
import com.replypilot.ai.data.Product
import com.replypilot.ai.data.ShopInfo
import com.replypilot.ai.data.ShopRepository
import com.replypilot.ai.service.ActivityFeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// ---------------- Products ----------------

@Composable
fun ProductsScreen(shopRepository: ShopRepository, scope: CoroutineScope) {
    val products by shopRepository.products.collectAsState(initial = emptyList())
    var editTarget by remember { mutableStateOf<Product?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val shownProducts = if (query.isBlank()) products else products.filter {
        it.name.contains(query, ignoreCase = true) || it.note.contains(query, ignoreCase = true) || it.size.contains(query, ignoreCase = true)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("পণ্য", style = MaterialTheme.typography.headlineSmall, color = Silver)
            Text("দাম বা স্টক বদলালে বটের উত্তরও নিজে থেকে বদলে যাবে। স্টক ০ হলে বট আর সেটা অফার করবে না।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("পণ্য খুঁজুন") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) { Text("নতুন পণ্য যোগ করুন") }
        }
        items(shownProducts, key = { it.id }) { product ->
            SectionCard(product.name) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("সাইজ: ${product.size} · দাম: ৳${product.priceTk}", modifier = Modifier.weight(1f))
                    StockBadge(product.stock)
                }
                if (product.note.isNotBlank()) Text(product.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { scope.launch { shopRepository.adjustStock(product.id, -1) } }) { Text("−1") }
                    OutlinedButton(onClick = { scope.launch { shopRepository.adjustStock(product.id, 1) } }) { Text("+1") }
                    OutlinedButton(onClick = { editTarget = product }) { Text("এডিট") }
                    OutlinedButton(onClick = { scope.launch { shopRepository.deleteProduct(product.id) } }) { Text("মুছুন") }
                }
            }
        }
        if (shownProducts.isEmpty()) {
            item { Text("কোনো পণ্য পাওয়া যায়নি।") }
        }
    }

    if (showAdd) {
        ProductDialog(
            initial = null,
            onDismiss = { showAdd = false },
            onSave = { product ->
                scope.launch { shopRepository.addProduct(product) }
                showAdd = false
            }
        )
    }
    editTarget?.let { target ->
        ProductDialog(
            initial = target,
            onDismiss = { editTarget = null },
            onSave = { product ->
                scope.launch { shopRepository.updateProduct(product) }
                editTarget = null
            }
        )
    }
}

@Composable
private fun ProductDialog(initial: Product?, onDismiss: () -> Unit, onSave: (Product) -> Unit) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var size by remember(initial) { mutableStateOf(initial?.size ?: "") }
    var price by remember(initial) { mutableStateOf(initial?.priceTk?.toString() ?: "") }
    var stock by remember(initial) { mutableStateOf(initial?.stock?.toString() ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "নতুন পণ্য" else "পণ্য এডিট") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("নাম") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = size, onValueChange = { size = it }, label = { Text("সাইজ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("দাম (৳)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = stock, onValueChange = { stock = it }, label = { Text("স্টক") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("নোট (যেমন: কটন ফুল স্লিভ)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) return@Button
                onSave(
                    (initial ?: Product()).copy(
                        name = name.trim(),
                        size = size.trim(),
                        priceTk = price.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        stock = stock.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        note = note.trim()
                    )
                )
            }) { Text("সেভ করুন") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("বাতিল") } }
    )
}

// ---------------- Orders ----------------

@Composable
fun OrdersScreen(
    ordersRepository: OrdersRepository,
    shopRepository: ShopRepository,
    scope: CoroutineScope,
    prefill: HistoryEntry?,
    onPrefillConsumed: () -> Unit
) {
    val orders by ordersRepository.orders.collectAsState(initial = emptyList())
    val products by shopRepository.products.collectAsState(initial = emptyList())
    val shopInfo by shopRepository.shopInfo.collectAsState(initial = ShopInfo())
    var showAdd by remember { mutableStateOf(false) }
    var customer by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1") }
    var dhakaDelivery by remember { mutableStateOf(true) }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var platformText by remember { mutableStateOf("") }

    LaunchedEffect(prefill) {
        if (prefill != null) {
            customer = prefill.sender
            platformText = prefill.platform
            showAdd = true
            onPrefillConsumed()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("অর্ডার", style = MaterialTheme.typography.headlineSmall, color = Silver)
            Text("অর্ডার কনফার্ম করলে সেই পণ্যের স্টক নিজে থেকে কমে যাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) { Text("নতুন অর্ডার যোগ করুন") }
        }
        items(orders, key = { it.id }) { order ->
            SectionCard("${order.productName} × ${order.qty} — ৳${order.totalTk}") {
                Row(verticalAlignment = Alignment.CenterVertically) { StatusPill(order.status) }
                Text("কাস্টমার: ${order.customer} (${order.platform})")
                Text("ফোন: ${order.phone} · ঠিকানা: ${order.address}", style = MaterialTheme.typography.bodySmall)
                Text("সময়: ${formatTime(order.timeMillis)} · স্ট্যাটাস: ${order.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NEW", "CONFIRMED", "DELIVERED", "CANCELLED").forEach { status ->
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (status == "CONFIRMED" && order.status == "NEW") {
                                        val product = products.firstOrNull { it.name == order.productName }
                                        if (product != null) shopRepository.adjustStock(product.id, -order.qty)
                                    }
                                    ordersRepository.update(order.copy(status = status))
                                }
                            }
                        ) { Text(status, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                OutlinedButton(onClick = { scope.launch { ordersRepository.delete(order.id) } }) { Text("মুছুন") }
            }
        }
        if (orders.isEmpty()) {
            item { Text("এখনো কোনো অর্ডার নেই।") }
        }
    }

    if (showAdd) {
        val qty = qtyText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val delivery = if (dhakaDelivery) shopInfo.deliveryDhaka else shopInfo.deliveryOutside
        val total = (selectedProduct?.priceTk ?: 0) * qty + delivery
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("নতুন অর্ডার") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("পণ্য বাছুন:", style = MaterialTheme.typography.titleSmall)
                    products.forEach { product ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { selectedProduct = product }) {
                            RadioButton(selected = selectedProduct?.id == product.id, onClick = { selectedProduct = product })
                            Text("${product.name} — ৳${product.priceTk} (স্টক ${product.stock})")
                        }
                    }
                    OutlinedTextField(value = customer, onValueChange = { customer = it }, label = { Text("কাস্টমারের নাম") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("ফোন") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("ঠিকানা") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = qtyText, onValueChange = { qtyText = it }, label = { Text("পরিমাণ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = dhakaDelivery, onClick = { dhakaDelivery = true })
                        Text("ঢাকা (৳$delivery)")
                        RadioButton(selected = !dhakaDelivery, onClick = { dhakaDelivery = false })
                        Text("ঢাকার বাইরে")
                    }
                    Text("মোট: ৳$total  (পণ্য + ডেলিভারি)", style = MaterialTheme.typography.titleSmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val product = selectedProduct ?: return@Button
                    scope.launch {
                        ordersRepository.add(
                            OrderEntry(
                                customer = customer.trim().ifBlank { "Unknown" },
                                platform = platformText.trim(),
                                productName = product.name,
                                qty = qty,
                                unitPriceTk = product.priceTk,
                                deliveryTk = delivery,
                                totalTk = total,
                                phone = phone.trim(),
                                address = address.trim(),
                                status = "NEW"
                            )
                        )
                    }
                    showAdd = false
                    customer = ""
                    phone = ""
                    address = ""
                    qtyText = "1"
                    selectedProduct = null
                    platformText = ""
                }) { Text("সেভ করুন") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("বাতিল") } }
        )
    }
}

// ---------------- History ----------------

@Composable
fun HistoryScreen(historyRepository: HistoryRepository, listenerStatusRepository: ListenerStatusRepository, scope: CoroutineScope, onCreateOrder: (HistoryEntry) -> Unit) {
    val entries by historyRepository.entries.collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }
    // v1.3.1: ActivityFeed now supports several listeners — Home subscribes too,
    // so the log is visible on both tabs. Log state is isolated in this
    // composable and posted on the main thread.
    // v1.3.2: merge with the persisted log (last 30 lines in the listener
    // DataStore) so the log is not empty after a process restart.
    val logScope = rememberCoroutineScope()
    var logLines by remember { mutableStateOf(ActivityFeed.snapshot()) }
    val persistedLog by listenerStatusRepository.logLines.collectAsState(initial = emptyList())
    val displayLog = remember(logLines, persistedLog) { (logLines + persistedLog).distinct().take(30) }
    var logVisible by remember { mutableStateOf(30) }
    DisposableEffect(Unit) {
        val feedListener: (List<String>) -> Unit = { snapshot -> logScope.launch { logLines = snapshot } }
        ActivityFeed.addListener(feedListener)
        onDispose { ActivityFeed.removeListener(feedListener) }
    }
    val platforms = listOf("All") + entries.map { it.platform }.distinct()
    val shown = entries.filter {
        (filter == "All" || it.platform == filter) &&
            (query.isBlank() || it.text.contains(query, ignoreCase = true) || it.sender.contains(query, ignoreCase = true) || it.reply.contains(query, ignoreCase = true))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("ইনবক্স / ইতিহাস", style = MaterialTheme.typography.headlineSmall, color = Silver)
            Text("অ্যাপ বন্ধ করলেও এই ইতিহাস থাকবে। যেকোনো মেসেজ থেকে অর্ডার বানানো যাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("মেসেজ খুঁজুন") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                platforms.forEach { p ->
                    FilterChip(selected = filter == p, onClick = { filter = p }, label = { Text(p) })
                }
            }
            OutlinedButton(onClick = { scope.launch { historyRepository.clear() } }, modifier = Modifier.fillMaxWidth()) { Text("ইতিহাস মুছুন") }
        }
        item {
            Text("লাইভ লগ", style = MaterialTheme.typography.titleLarge)
            Text("সর্বশেষ ${displayLog.size}টি ঘটনা — ৩০টি করে দেখানো হচ্ছে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(displayLog.take(logVisible), key = { it }) { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
        }
        if (displayLog.isEmpty()) {
            item { Text("এখনো কোনো লাইভ লগ নেই।", style = MaterialTheme.typography.bodySmall) }
        } else if (displayLog.size > logVisible) {
            item {
                OutlinedButton(onClick = { logVisible += 30 }, modifier = Modifier.fillMaxWidth()) {
                    Text("আরও দেখুন (${displayLog.size - logVisible}টি বাকি)")
                }
            }
        }
        item { Text("সংরক্ষিত ইতিহাস", style = MaterialTheme.typography.titleLarge) }
        items(shown, key = { it.id }) { entry ->
            SectionCard("${entry.platform} · ${entry.sender}") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(formatTime(entry.timeMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    StatusPill(entry.status)
                }
                Text("মেসেজ: ${entry.text}")
                if (expandedId == entry.id) {
                    if (entry.reply.isNotBlank()) Text("উত্তর: ${entry.reply}")
                    OutlinedButton(onClick = { onCreateOrder(entry) }) { Text("এই মেসেজ থেকে অর্ডার বানান") }
                } else {
                    OutlinedButton(onClick = { expandedId = entry.id }) { Text("পুরোটা দেখুন") }
                }
            }
        }
        if (shown.isEmpty()) {
            item { Text("কোনো ইতিহাস নেই।") }
        }
    }
}

// ---------------- Shop info ----------------

@Composable
fun ShopInfoScreen(shopRepository: ShopRepository, scope: CoroutineScope) {
    val shopInfo by shopRepository.shopInfo.collectAsState(initial = ShopInfo())
    var draft by remember { mutableStateOf(shopInfo) }
    var draftDirty by remember { mutableStateOf(false) }
    var saveMessage by remember { mutableStateOf("") }
    fun setDraft(next: ShopInfo) { draft = next; draftDirty = true }
    // Initialise only until the user starts editing; re-applying on every
    // emission reset the form while typing.
    LaunchedEffect(shopInfo) { if (!draftDirty) draft = shopInfo }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("দোকানের তথ্য", style = MaterialTheme.typography.headlineSmall, color = Silver)
            Text("এখানে যা বদলাবে, বটের উত্তরেও তা বদলে যাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            SectionCard("দোকান") {
                ConfigField("ঠিকানা", draft.address) { setDraft(draft.copy(address = it)) }
                ConfigField("ডেলিভারি চার্জ — ঢাকা (৳)", draft.deliveryDhaka.toString()) { setDraft(draft.copy(deliveryDhaka = it.toIntOrNull()?.coerceAtLeast(0) ?: draft.deliveryDhaka)) }
                ConfigField("ডেলিভারি চার্জ — ঢাকার বাইরে (৳)", draft.deliveryOutside.toString()) { setDraft(draft.copy(deliveryOutside = it.toIntOrNull()?.coerceAtLeast(0) ?: draft.deliveryOutside)) }
                ConfigField("পেমেন্ট", draft.payment) { setDraft(draft.copy(payment = it)) }
                ConfigField("রিটার্ন (দিন)", draft.returnDays.toString()) { setDraft(draft.copy(returnDays = it.toIntOrNull()?.coerceAtLeast(0) ?: draft.returnDays)) }
            }
        }
        item {
            SectionCard("খোলার সময়") {
                ConfigField("খোলে (ঘণ্টা, 0-23)", draft.openHour.toString()) { setDraft(draft.copy(openHour = it.toIntOrNull()?.coerceIn(0, 23) ?: draft.openHour)) }
                ConfigField("বন্ধ হয় (ঘণ্টা, 0-23)", draft.closeHour.toString()) { setDraft(draft.copy(closeHour = it.toIntOrNull()?.coerceIn(0, 23) ?: draft.closeHour)) }
                OutlinedTextField(value = draft.closedMessage, onValueChange = { setDraft(draft.copy(closedMessage = it)) }, label = { Text("বন্ধ থাকলে উত্তর") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            SectionCard("মানুষের হাতে দেওয়া") {
                Text("কাস্টমার এই শব্দগুলোর যেকোনো একটা লিখলে বট উত্তর দেবে না, মালিককে জানাবে।", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = draft.handoverKeywords, onValueChange = { setDraft(draft.copy(handoverKeywords = it)) }, label = { Text("শব্দ (কমা দিয়ে আলাদা করুন)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            Button(onClick = {
                scope.launch {
                    shopRepository.saveShopInfo(draft)
                    draftDirty = false
                    saveMessage = "সেভ হয়েছে"
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("সেভ করুন") }
            if (saveMessage.isNotBlank()) Text(saveMessage, color = MaterialTheme.colorScheme.primary)
        }
    }
}
