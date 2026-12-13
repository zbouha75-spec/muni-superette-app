package com.example.data

import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleItemEntity
import com.example.data.local.SaleWithItems
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val lowStockThreshold: Int,
    val expiryWarningDays: Int,
    val products: List<ProductEntity>,
    val sales: List<SaleWithItems>
)

object BackupManager {
    private const val CURRENT_SCHEMA_VERSION = 1

    fun exportToJson(
        products: List<ProductEntity>,
        sales: List<SaleWithItems>,
        lowStockThreshold: Int,
        expiryWarningDays: Int,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("app", "MiniSuperette")
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("exportedAtMillis", exportedAtMillis)
            put("lowStockThreshold", lowStockThreshold)
            put("expiryWarningDays", expiryWarningDays)

            val productsArray = JSONArray()
            products.forEach { product ->
                productsArray.put(
                    JSONObject().apply {
                        put("id", product.id)
                        put("name", product.name)
                        put("barcode", product.barcode)
                        put("priceDzd", product.priceDzd)
                        put("quantity", product.quantity)
                        if (product.expiryDateMillis != null) {
                            put("expiryDateMillis", product.expiryDateMillis)
                        } else {
                            put("expiryDateMillis", JSONObject.NULL)
                        }
                        if (product.lowStockThreshold != null) {
                            put("lowStockThreshold", product.lowStockThreshold)
                        } else {
                            put("lowStockThreshold", JSONObject.NULL)
                        }
                        put("createdAtMillis", product.createdAtMillis)
                        put("updatedAtMillis", product.updatedAtMillis)
                    }
                )
            }
            put("products", productsArray)

            val salesArray = JSONArray()
            sales.forEach { saleWithItems ->
                val sale = saleWithItems.sale
                val itemsArray = JSONArray()
                saleWithItems.items.forEach { item ->
                    itemsArray.put(
                        JSONObject().apply {
                            put("productId", item.productId ?: JSONObject.NULL)
                            put("productName", item.productName)
                            put("barcode", item.barcode)
                            put("unitPriceDzd", item.unitPriceDzd)
                            put("quantitySold", item.quantitySold)
                            put("lineTotalDzd", item.lineTotalDzd)
                        }
                    )
                }
                salesArray.put(
                    JSONObject().apply {
                        put("id", sale.id)
                        put("timestampMillis", sale.timestampMillis)
                        put("totalDzd", sale.totalDzd)
                        put("totalItemsCount", sale.totalItemsCount)
                        put("items", itemsArray)
                    }
                )
            }
            put("sales", salesArray)
        }
        return root.toString(2)
    }

    fun parseFromJson(jsonString: String): BackupPayload {
        val root = JSONObject(jsonString)
        val appName = root.optString("app", "")
        if (appName != "MiniSuperette" || !root.has("products")) {
            throw IllegalArgumentException("ملف النسخة الاحتياطية غير صالح أو غير متوافق")
        }

        val schemaVersion = root.optInt("schemaVersion", CURRENT_SCHEMA_VERSION)
        val exportedAt = root.optLong("exportedAtMillis", System.currentTimeMillis())
        val lowStockThreshold = root.optInt("lowStockThreshold", 5).coerceIn(0, 10000)
        val expiryWarningDays = root.optInt("expiryWarningDays", 14).coerceIn(1, 365)

        val productsArray = root.getJSONArray("products")
        val products = mutableListOf<ProductEntity>()
        val seenBarcodes = HashSet<String>()
        for (i in 0 until productsArray.length()) {
            val obj = productsArray.getJSONObject(i)
            val name = obj.getString("name").trim()
            val barcode = obj.getString("barcode").trim()
            if (name.isEmpty() || barcode.isEmpty()) {
                throw IllegalArgumentException("بيانات منتج غير مكتملة في النسخة الاحتياطية")
            }
            if (!seenBarcodes.add(barcode)) {
                throw IllegalArgumentException("يوجد باركود مكرر في ملف النسخة الاحتياطية: $barcode")
            }
            val expiry = if (obj.isNull("expiryDateMillis")) null else obj.getLong("expiryDateMillis")
            val customThreshold = if (obj.isNull("lowStockThreshold")) null else obj.getInt("lowStockThreshold")
            products.add(
                ProductEntity(
                    id = obj.optLong("id", 0L),
                    name = name,
                    barcode = barcode,
                    priceDzd = obj.getDouble("priceDzd").coerceAtLeast(0.0),
                    quantity = obj.getInt("quantity").coerceAtLeast(0),
                    expiryDateMillis = expiry,
                    lowStockThreshold = customThreshold,
                    createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                    updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis())
                )
            )
        }

        val sales = mutableListOf<SaleWithItems>()
        if (root.has("sales")) {
            val salesArray = root.getJSONArray("sales")
            for (i in 0 until salesArray.length()) {
                val saleObj = salesArray.getJSONObject(i)
                val saleEntity = SaleEntity(
                    id = 0L,
                    timestampMillis = saleObj.getLong("timestampMillis"),
                    totalDzd = saleObj.getDouble("totalDzd").coerceAtLeast(0.0),
                    totalItemsCount = saleObj.getInt("totalItemsCount").coerceAtLeast(0)
                )
                val itemsArray = saleObj.optJSONArray("items") ?: JSONArray()
                val saleItems = mutableListOf<SaleItemEntity>()
                for (j in 0 until itemsArray.length()) {
                    val itemObj = itemsArray.getJSONObject(j)
                    val productId = if (itemObj.isNull("productId")) null else itemObj.getLong("productId")
                    saleItems.add(
                        SaleItemEntity(
                            id = 0L,
                            saleId = 0L,
                            productId = productId,
                            productName = itemObj.getString("productName"),
                            barcode = itemObj.getString("barcode"),
                            unitPriceDzd = itemObj.getDouble("unitPriceDzd"),
                            quantitySold = itemObj.getInt("quantitySold"),
                            lineTotalDzd = itemObj.getDouble("lineTotalDzd")
                        )
                    )
                }
                sales.add(SaleWithItems(sale = saleEntity, items = saleItems))
            }
        }

        return BackupPayload(
            schemaVersion = schemaVersion,
            exportedAtMillis = exportedAt,
            lowStockThreshold = lowStockThreshold,
            expiryWarningDays = expiryWarningDays,
            products = products,
            sales = sales
        )
    }
}
