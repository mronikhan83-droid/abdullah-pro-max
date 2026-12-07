package com.replypilot.ai.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.ordersStore by preferencesDataStore(name = "replypilot_orders")

/** Status: NEW, CONFIRMED, DELIVERED, CANCELLED */
data class OrderEntry(
    val id: String = UUID.randomUUID().toString(),
    val timeMillis: Long = System.currentTimeMillis(),
    val customer: String = "",
    val platform: String = "",
    val productName: String = "",
    val qty: Int = 1,
    val unitPriceTk: Int = 0,
    val deliveryTk: Int = 0,
    val totalTk: Int = 0,
    val phone: String = "",
    val address: String = "",
    val status: String = "NEW"
)

class OrdersRepository(private val context: Context) {
    private object Keys {
        val orders = stringPreferencesKey("orders_json")
    }

    val orders: Flow<List<OrderEntry>> = context.ordersStore.data.map { prefs: Preferences ->
        val raw = prefs[Keys.orders].orEmpty()
        if (raw.isBlank()) emptyList() else parse(raw)
    }.flowOn(Dispatchers.IO)

    suspend fun add(order: OrderEntry) {
        val current = orders.first()
        val updated = (listOf(order) + current).take(200)
        replaceLocal(updated)
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_ORDERS)
    }

    suspend fun replaceLocal(list: List<OrderEntry>) {
        context.ordersStore.edit { prefs: MutablePreferences -> prefs[Keys.orders] = toJson(list) }
    }

    suspend fun update(order: OrderEntry) {
        val current = orders.first()
        replaceLocal(current.map { if (it.id == order.id) order else it })
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_ORDERS)
    }

    suspend fun delete(id: String) {
        val current = orders.first()
        replaceLocal(current.filter { it.id != id })
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_ORDERS)
    }

    private fun parse(raw: String): List<OrderEntry> {
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.optJSONObject(i) ?: JSONObject()
                OrderEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    timeMillis = o.optLong("time", 0L),
                    customer = o.optString("customer", ""),
                    platform = o.optString("platform", ""),
                    productName = o.optString("product", ""),
                    qty = o.optInt("qty", 1),
                    unitPriceTk = o.optInt("unitPrice", 0),
                    deliveryTk = o.optInt("delivery", 0),
                    totalTk = o.optInt("total", 0),
                    phone = o.optString("phone", ""),
                    address = o.optString("address", ""),
                    status = o.optString("status", "NEW")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun toJson(list: List<OrderEntry>): String {
        val array = JSONArray()
        list.forEach { e ->
            array.put(JSONObject().apply {
                put("id", e.id)
                put("time", e.timeMillis)
                put("customer", e.customer)
                put("platform", e.platform)
                put("product", e.productName)
                put("qty", e.qty)
                put("unitPrice", e.unitPriceTk)
                put("delivery", e.deliveryTk)
                put("total", e.totalTk)
                put("phone", e.phone)
                put("address", e.address)
                put("status", e.status)
            })
        }
        return array.toString()
    }
}
