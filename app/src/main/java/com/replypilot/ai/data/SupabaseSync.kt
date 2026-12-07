package com.replypilot.ai.data

import android.content.Context
import com.replypilot.ai.network.SupabaseClient
import com.replypilot.ai.network.SupabaseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Write-through sync between the local DataStore cache and Supabase.
 *  - Every local change marks its kind "dirty" and queues a push (replace-all of that table).
 *  - A pull never overwrites a kind that is dirty (it pushes it instead), so offline edits are not lost.
 *  - On pull, a non-empty remote table wins; an empty remote table is seeded from local data.
 * All work is serialized by one mutex.
 */
class SupabaseSync private constructor(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val cfgRepo = SupabaseConfigRepository(app)
    private val client = SupabaseClient(cfgRepo)
    private val shop = ShopRepository(app)
    private val training = TrainingRepository(app)
    private val orders = OrdersRepository(app)
    private val history = HistoryRepository(app)

    val config get() = cfgRepo.config
    suspend fun currentConfig() = cfgRepo.current()
    suspend fun saveConnection(url: String, key: String, email: String) = cfgRepo.saveConnection(url, key, email)

    /** Called by the repositories after a local change. */
    suspend fun markChanged(kind: String) {
        if (!cfgRepo.current().signedIn) return
        cfgRepo.setDirty(kind, true)
        scope.launch { mutex.withLock { pushIfDirty(kind) } }
    }

    private fun errText(e: Exception): String = when (e) {
        is SupabaseException -> e.message ?: "Supabase error"
        else -> "নেটওয়ার্ক সমস্যা: " + (e.message ?: e.javaClass.simpleName)
    }

    private suspend fun pushIfDirty(kind: String) {
        if (!cfgRepo.current().dirty.contains(kind)) return
        try {
            push(kind)
            cfgRepo.setDirty(kind, false)
            cfgRepo.setSyncOk(System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cfgRepo.setError(errText(e))
        }
    }

    private suspend fun push(kind: String) {
        when (kind) {
            KIND_PRODUCTS -> {
                val list = shop.currentProducts()
                val rows = JSONArray()
                list.forEachIndexed { i, p ->
                    rows.put(JSONObject().put("id", p.id).put("name", p.name).put("size", p.size)
                        .put("price", p.priceTk).put("stock", p.stock).put("note", p.note).put("pos", i))
                }
                client.replaceAll("shop_products", rows, list.map { it.id })
            }
            KIND_SHOP -> {
                val row = JSONObject().put("id", 1).put("data", JSONObject(shop.shopInfoToJson(shop.currentShopInfo())))
                client.upsert("shop_info", JSONArray().put(row))
            }
            KIND_TRAINING -> {
                val list = training.currentEntries()
                val rows = JSONArray()
                list.forEachIndexed { i, t ->
                    rows.put(JSONObject().put("id", t.id).put("question", t.question).put("answer", t.answer).put("pos", i))
                }
                client.replaceAll("shop_training", rows, list.map { it.id })
            }
            KIND_ORDERS -> {
                val list = orders.orders.firstValue()
                val rows = JSONArray()
                list.forEach { o ->
                    rows.put(JSONObject().put("id", o.id).put("time_ms", o.timeMillis).put("customer", o.customer)
                        .put("platform", o.platform).put("product", o.productName).put("qty", o.qty)
                        .put("unit_price", o.unitPriceTk).put("delivery", o.deliveryTk).put("total", o.totalTk)
                        .put("phone", o.phone).put("address", o.address).put("status", o.status))
                }
                client.replaceAll("shop_orders", rows, list.map { it.id })
            }
            KIND_HISTORY -> {
                val list = history.entries.firstValue().filter { it.status != "SKIPPED" }
                val rows = JSONArray()
                list.forEach { h ->
                    rows.put(JSONObject().put("id", h.id).put("time_ms", h.timeMillis).put("platform", h.platform)
                        .put("sender", h.sender).put("message", h.text).put("reply", h.reply).put("status", h.status))
                }
                client.replaceAll("shop_history", rows, list.map { it.id })
            }
        }
    }

    private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.firstValue(): T = this.first()

    private suspend fun pullKind(kind: String) {
        if (cfgRepo.current().dirty.contains(kind)) {
            pushIfDirty(kind)
            return
        }
        when (kind) {
            KIND_PRODUCTS -> {
                val rows = client.select("shop_products", listOf("order" to "pos.asc"))
                if (rows.length() > 0) {
                    shop.saveProductsLocal(List(rows.length()) { i ->
                        val o = rows.getJSONObject(i)
                        Product(o.optString("id"), o.optString("name"), o.optString("size"),
                            o.optInt("price"), o.optInt("stock"), o.optString("note"))
                    })
                } else if (shop.savedProductsOrNull()?.isNotEmpty() == true) push(kind)
            }
            KIND_SHOP -> {
                val rows = client.select("shop_info", listOf("id" to "eq.1"))
                if (rows.length() > 0) {
                    shop.saveShopInfoLocal(shop.parseShopInfo(rows.getJSONObject(0).optJSONObject("data")?.toString().orEmpty()))
                } else if (shop.savedShopInfoOrNull() != null) push(kind)
            }
            KIND_TRAINING -> {
                val rows = client.select("shop_training", listOf("order" to "pos.asc"))
                if (rows.length() > 0) {
                    training.saveLocal(List(rows.length()) { i ->
                        val o = rows.getJSONObject(i)
                        TrainedAnswer(o.optString("id"), o.optString("question"), o.optString("answer"))
                    })
                } else if (training.savedEntriesOrNull()?.isNotEmpty() == true) push(kind)
            }
            KIND_ORDERS -> {
                val rows = client.select("shop_orders", listOf("order" to "time_ms.desc", "limit" to "200"))
                if (rows.length() > 0) {
                    orders.replaceLocal(List(rows.length()) { i ->
                        val o = rows.getJSONObject(i)
                        OrderEntry(o.optString("id"), o.optLong("time_ms"), o.optString("customer"), o.optString("platform"),
                            o.optString("product"), o.optInt("qty", 1), o.optInt("unit_price"), o.optInt("delivery"),
                            o.optInt("total"), o.optString("phone"), o.optString("address"), o.optString("status", "NEW"))
                    })
                } else if (orders.orders.firstValue().isNotEmpty()) push(kind)
            }
            KIND_HISTORY -> {
                val rows = client.select("shop_history", listOf("order" to "time_ms.desc", "limit" to "100"))
                if (rows.length() > 0) {
                    history.replaceLocal(List(rows.length()) { i ->
                        val o = rows.getJSONObject(i)
                        HistoryEntry(o.optString("id"), o.optLong("time_ms"), o.optString("platform"), o.optString("sender"),
                            o.optString("message"), o.optString("reply"), o.optString("status", "SENT"))
                    })
                } else if (history.entries.firstValue().any { it.status != "SKIPPED" }) push(kind)
            }
        }
    }

    /** Pull everything now. Returns null on success, or an error message. */
    suspend fun pullAll(): String? = mutex.withLock {
        if (!cfgRepo.current().signedIn) return@withLock null
        try {
            ALL_KINDS.forEach { pullKind(it) }
            cfgRepo.setSyncOk(System.currentTimeMillis())
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = errText(e)
            cfgRepo.setError(msg)
            msg
        }
    }

    /** Cheap guard used before every AI reply: pull only if the last sync is older than [maxAgeMs]. */
    suspend fun pullIfStale(maxAgeMs: Long) {
        val cfg = cfgRepo.current()
        if (!cfg.signedIn) return
        if (System.currentTimeMillis() - cfg.lastSyncMs < maxAgeMs) return
        pullAll()
    }

    fun pullInBackground() {
        scope.launch { pullAll() }
    }

    /** Sign in, make sure this account is an owner, then pull. Returns null on success, else an error message. */
    suspend fun signInAndSync(url: String, key: String, email: String, password: String): String? {
        return try {
            cfgRepo.saveConnection(url, key, email)
            client.signIn(url, key, email, password)
            if (!client.isOwner()) {
                cfgRepo.clearTokens()
                return "এই অ্যাকাউন্ট দোকানের মালিক হিসেবে যুক্ত নেই (shop_owners টেবিলে ইউজার আইডি দিন)।"
            }
            pullAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errText(e)
        }
    }

    suspend fun signOut() {
        cfgRepo.clearTokens()
    }

    companion object {
        const val KIND_PRODUCTS = "products"
        const val KIND_SHOP = "shop"
        const val KIND_TRAINING = "training"
        const val KIND_ORDERS = "orders"
        const val KIND_HISTORY = "history"
        private val ALL_KINDS = listOf(KIND_PRODUCTS, KIND_SHOP, KIND_TRAINING, KIND_ORDERS, KIND_HISTORY)

        @Volatile private var instance: SupabaseSync? = null
        fun get(context: Context): SupabaseSync =
            instance ?: synchronized(this) { instance ?: SupabaseSync(context).also { instance = it } }
    }
}
