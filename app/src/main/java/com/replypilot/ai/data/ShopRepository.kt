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

private val Context.shopStore by preferencesDataStore(name = "replypilot_shop")

data class Product(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val size: String = "",
    val priceTk: Int = 0,
    val stock: Int = 0,
    val note: String = ""
)

data class ShopInfo(
    val address: String = "",
    val deliveryDhaka: Int = 60,
    val deliveryOutside: Int = 120,
    val payment: String = "bKash or COD",
    val returnDays: Int = 3,
    val openHour: Int = 10,
    val closeHour: Int = 22,
    val closedMessage: String = "দোকান এখন বন্ধ আছে। দোকান খুললে মালিক শীঘ্রই উত্তর দেবেন।",
    val handoverKeywords: String = "মানুষ, মালিক, কল, ফোনে কথা, human, owner"
)

fun defaultProducts(): List<Product> = listOf(
    Product(id = "red-shirt", name = "লাল শার্ট", size = "M", priceTk = 850, stock = 12, note = "কটন ফুল স্লিভ"),
    Product(id = "white-panjabi", name = "সাদা পাঞ্জাবি", size = "L", priceTk = 1450, stock = 0, note = ""),
    Product(id = "leather-sandal", name = "চামড়ার স্যান্ডেল", size = "40-44", priceTk = 1200, stock = 3, note = "")
)

class ShopRepository(private val context: Context) {
    private object Keys {
        val products = stringPreferencesKey("products_json")
        val shop = stringPreferencesKey("shop_json")
    }

    val products: Flow<List<Product>> = context.shopStore.data.map { prefs: Preferences ->
        val raw = prefs[Keys.products].orEmpty()
        if (raw.isBlank()) defaultProducts() else parseProducts(raw)
    }.flowOn(Dispatchers.IO)

    val shopInfo: Flow<ShopInfo> = context.shopStore.data.map { prefs: Preferences ->
        val raw = prefs[Keys.shop].orEmpty()
        if (raw.isBlank()) ShopInfo() else parseShopInfo(raw)
    }.flowOn(Dispatchers.IO)

    suspend fun currentProducts(): List<Product> = products.first()
    suspend fun currentShopInfo(): ShopInfo = shopInfo.first()

    suspend fun saveProducts(list: List<Product>) {
        saveProductsLocal(list)
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_PRODUCTS)
    }

    suspend fun saveShopInfo(info: ShopInfo) {
        saveShopInfoLocal(info)
        SupabaseSync.get(context).markChanged(SupabaseSync.KIND_SHOP)
    }

    /** Local-only writes (used by the sync when pulling). */
    suspend fun saveProductsLocal(list: List<Product>) {
        context.shopStore.edit { prefs: MutablePreferences -> prefs[Keys.products] = productsToJson(list) }
    }

    suspend fun saveShopInfoLocal(info: ShopInfo) {
        context.shopStore.edit { prefs: MutablePreferences -> prefs[Keys.shop] = shopInfoToJson(info) }
    }

    suspend fun savedProductsOrNull(): List<Product>? {
        val raw = context.shopStore.data.first()[Keys.products].orEmpty()
        return if (raw.isBlank()) null else parseProducts(raw)
    }

    suspend fun savedShopInfoOrNull(): ShopInfo? {
        val raw = context.shopStore.data.first()[Keys.shop].orEmpty()
        return if (raw.isBlank()) null else parseShopInfo(raw)
    }

    suspend fun addProduct(product: Product) {
        saveProducts(currentProducts() + product)
    }

    suspend fun updateProduct(product: Product) {
        saveProducts(currentProducts().map { if (it.id == product.id) product else it })
    }

    suspend fun deleteProduct(id: String) {
        saveProducts(currentProducts().filter { it.id != id })
    }

    /** Change stock by [delta] (negative to decrement). Stock never goes below 0. */
    suspend fun adjustStock(id: String, delta: Int) {
        saveProducts(currentProducts().map {
            if (it.id == id) it.copy(stock = (it.stock + delta).coerceAtLeast(0)) else it
        })
    }

    private fun parseProducts(raw: String): List<Product> {
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val o = array.optJSONObject(i) ?: JSONObject()
                Product(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", ""),
                    size = o.optString("size", ""),
                    priceTk = o.optInt("price", 0),
                    stock = o.optInt("stock", 0),
                    note = o.optString("note", "")
                )
            }
        } catch (e: Exception) {
            defaultProducts()
        }
    }

    private fun productsToJson(list: List<Product>): String {
        val array = JSONArray()
        list.forEach { p ->
            array.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("size", p.size)
                put("price", p.priceTk)
                put("stock", p.stock)
                put("note", p.note)
            })
        }
        return array.toString()
    }

    fun parseShopInfo(raw: String): ShopInfo {
        return try {
            val o = JSONObject(raw)
            ShopInfo(
                address = o.optString("address", ""),
                deliveryDhaka = o.optInt("deliveryDhaka", 60),
                deliveryOutside = o.optInt("deliveryOutside", 120),
                payment = o.optString("payment", "bKash or COD"),
                returnDays = o.optInt("returnDays", 3),
                openHour = o.optInt("openHour", 10),
                closeHour = o.optInt("closeHour", 22),
                closedMessage = o.optString("closedMessage", ShopInfo().closedMessage),
                handoverKeywords = o.optString("handoverKeywords", ShopInfo().handoverKeywords)
            )
        } catch (e: Exception) {
            ShopInfo()
        }
    }

    fun shopInfoToJson(info: ShopInfo): String {
        return JSONObject().apply {
            put("address", info.address)
            put("deliveryDhaka", info.deliveryDhaka)
            put("deliveryOutside", info.deliveryOutside)
            put("payment", info.payment)
            put("returnDays", info.returnDays)
            put("openHour", info.openHour)
            put("closeHour", info.closeHour)
            put("closedMessage", info.closedMessage)
            put("handoverKeywords", info.handoverKeywords)
        }.toString()
    }
}

/** Build the system prompt the AI actually uses, from the live shop data.
 *  v1.4.0: the owner's trained Q&A pairs are appended as well, so the model
 *  also answers paraphrased versions of trained questions from them. */
fun buildEffectivePrompt(products: List<Product>, shop: ShopInfo, trained: List<TrainedAnswer> = emptyList()): String {
    val sb = StringBuilder()
    sb.append("You are JDH Fashion online fashion shop's sales assistant. Friendly tone. Reply in the customer's language (usually Bengali), short answer. Only answer from the information below, do not invent anything.\n\n")
    val available = products.filter { it.stock > 0 }
    val outOfStock = products.filter { it.stock <= 0 }
    sb.append("Products in stock:\n")
    if (available.isEmpty()) {
        sb.append("- None currently in stock.\n")
    } else {
        available.forEach { p ->
            sb.append("- ${p.name} (${p.size}) — ৳${p.priceTk}, stock ${p.stock}")
            if (p.note.isNotBlank()) sb.append(", ${p.note}")
            sb.append("\n")
        }
    }
    if (outOfStock.isNotEmpty()) {
        sb.append("Out of stock — do NOT offer these unless the customer asks about them by name; then say they are out of stock:\n")
        outOfStock.forEach { p ->
            sb.append("- ${p.name} (${p.size}) — ৳${p.priceTk}, out of stock\n")
        }
    }
    sb.append("\nShop: ")
    if (shop.address.isNotBlank()) sb.append("address ${shop.address}; ")
    sb.append("delivery Dhaka ৳${shop.deliveryDhaka}, outside Dhaka ৳${shop.deliveryOutside}, 2-3 days; ")
    sb.append("payment ${shop.payment}; return within ${shop.returnDays} days; ")
    sb.append("open ${shop.openHour}:00 to ${shop.closeHour}:00.\n")
    sb.append("To take an order, ask product, quantity, name, phone number and address; tell total = price x quantity + delivery charge.\n")
    sb.append("If the answer is not in the information, say \"দোকানের মালিক শীঘ্রই জানাবেন\" — do not invent more. Do not chat about topics outside the shop, only say how JDH Fashion can help.")
    sb.append(trainingPromptSection(trained))
    return sb.toString()
}
