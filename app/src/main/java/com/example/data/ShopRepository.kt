package com.example.data

import androidx.room.withTransaction
import com.example.data.local.MiniSuperetteDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.local.ProductDao
import com.example.data.local.ProductEntity
import com.example.data.local.SaleDao
import com.example.data.local.SaleEntity
import com.example.data.local.SaleItemEntity
import com.example.data.local.SaleWithItems
import kotlinx.coroutines.flow.Flow

sealed class SaveProductResult {
    data class Success(val product: ProductEntity) : SaveProductResult()
    data class DuplicateBarcode(val existingProductName: String) : SaveProductResult()
    data class ValidationError(val message: String) : SaveProductResult()
}

data class CartLineInput(
    val productId: Long,
    val quantity: Int
)

sealed class CompleteSaleResult {
    data class Success(
        val saleId: Long,
        val totalDzd: Double,
        val totalItems: Int,
        val items: List<SaleItemEntity>,
        val timestampMillis: Long
    ) : CompleteSaleResult()

    data class InsufficientStock(
        val productName: String,
        val availableQuantity: Int,
        val requestedQuantity: Int
    ) : CompleteSaleResult()

    data class Error(val message: String) : CompleteSaleResult()
}

sealed class ImportBackupResult {
    data class Success(val productsCount: Int, val salesCount: Int) : ImportBackupResult()
    data class Error(val message: String) : ImportBackupResult()
}

private class InsufficientStockTransactionException(
    val productName: String,
    val availableQuantity: Int,
    val requestedQuantity: Int
) : RuntimeException()

private class ProductMissingTransactionException(
    val productId: Long
) : RuntimeException()

class ShopRepository(
    private val database: MiniSuperetteDatabase,
    private val preferencesRepository: PreferencesRepository? = null
) {
    private val productDao: ProductDao = database.productDao()
    private val saleDao: SaleDao = database.saleDao()

    val products: Flow<List<ProductEntity>> = productDao.observeAllProducts()
    val salesHistory: Flow<List<SaleWithItems>> = saleDao.observeSalesWithItems()

    suspend fun findProductByBarcode(barcode: String): ProductEntity? {
        val cleaned = barcode.trim()
        if (cleaned.isEmpty()) return null
        return productDao.getByBarcode(cleaned)
    }

    suspend fun findProductById(id: Long): ProductEntity? {
        return productDao.getById(id)
    }

    suspend fun saveProduct(
        id: Long = 0L,
        name: String,
        barcode: String,
        priceDzd: Double,
        quantity: Int,
        expiryDateMillis: Long?,
        lowStockThreshold: Int?
    ): SaveProductResult {
        val trimmedName = name.trim()
        val trimmedBarcode = barcode.trim()

        if (trimmedName.isEmpty()) {
            return SaveProductResult.ValidationError("يرجى إدخال اسم المنتج")
        }
        if (trimmedBarcode.isEmpty()) {
            return SaveProductResult.ValidationError("يرجى إدخال رقم الباركود")
        }
        if (priceDzd < 0.0) {
            return SaveProductResult.ValidationError("سعر البيع يجب أن يكون أكبر من أو يساوي 0")
        }
        if (quantity < 0) {
            return SaveProductResult.ValidationError("الكمية يجب أن تكون 0 أو أكثر")
        }

        val existingByBarcode = productDao.getByBarcode(trimmedBarcode)
        if (existingByBarcode != null && existingByBarcode.id != id) {
            return SaveProductResult.DuplicateBarcode(existingByBarcode.name)
        }

        val now = System.currentTimeMillis()
        return if (id == 0L) {
            val newProduct = ProductEntity(
                name = trimmedName,
                barcode = trimmedBarcode,
                priceDzd = priceDzd,
                quantity = quantity,
                expiryDateMillis = expiryDateMillis,
                lowStockThreshold = lowStockThreshold,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            val insertedId = productDao.insert(newProduct)
            SaveProductResult.Success(newProduct.copy(id = insertedId))
        } else {
            val existing = productDao.getById(id)
                ?: return SaveProductResult.ValidationError("المنتج غير موجود في قاعدة البيانات")
            val updated = existing.copy(
                name = trimmedName,
                barcode = trimmedBarcode,
                priceDzd = priceDzd,
                quantity = quantity,
                expiryDateMillis = expiryDateMillis,
                lowStockThreshold = lowStockThreshold,
                updatedAtMillis = now
            )
            productDao.update(updated)
            SaveProductResult.Success(updated)
        }
    }

    suspend fun deleteProduct(id: Long) {
        productDao.deleteById(id)
    }

    suspend fun completeSale(lines: List<CartLineInput>): CompleteSaleResult {
        if (lines.isEmpty()) {
            return CompleteSaleResult.Error("الفاتورة فارغة، أضف منتجًا واحدًا على الأقل")
        }
        if (lines.any { it.quantity <= 0 }) {
            return CompleteSaleResult.Error("الكمية المباعة يجب أن تكون أكبر من صفر")
        }

        val consolidated = lines
            .groupBy { it.productId }
            .map { (productId, items) ->
                CartLineInput(productId = productId, quantity = items.sumOf { it.quantity })
            }

        return try {
            database.withTransaction {
                val now = System.currentTimeMillis()
                val saleItems = mutableListOf<SaleItemEntity>()
                var totalDzd = 0.0
                var totalItems = 0

                for (line in consolidated) {
                    val product = productDao.getById(line.productId)
                        ?: throw ProductMissingTransactionException(line.productId)

                    if (product.quantity < line.quantity) {
                        throw InsufficientStockTransactionException(
                            productName = product.name,
                            availableQuantity = product.quantity,
                            requestedQuantity = line.quantity
                        )
                    }

                    val updatedRows = productDao.decrementStockIfAvailable(
                        productId = product.id,
                        qty = line.quantity,
                        updatedAt = now
                    )
                    if (updatedRows == 0) {
                        val refreshed = productDao.getById(product.id)
                        throw InsufficientStockTransactionException(
                            productName = product.name,
                            availableQuantity = refreshed?.quantity ?: 0,
                            requestedQuantity = line.quantity
                        )
                    }

                    val lineTotal = product.priceDzd * line.quantity
                    totalDzd += lineTotal
                    totalItems += line.quantity
                    saleItems.add(
                        SaleItemEntity(
                            saleId = 0L,
                            productId = product.id,
                            productName = product.name,
                            barcode = product.barcode,
                            unitPriceDzd = product.priceDzd,
                            quantitySold = line.quantity,
                            lineTotalDzd = lineTotal
                        )
                    )
                }

                val saleId = saleDao.insertSale(
                    SaleEntity(
                        timestampMillis = now,
                        totalDzd = totalDzd,
                        totalItemsCount = totalItems
                    )
                )
                val itemsWithSaleId = saleItems.map { it.copy(saleId = saleId) }
                saleDao.insertSaleItems(itemsWithSaleId)

                CompleteSaleResult.Success(
                    saleId = saleId,
                    totalDzd = totalDzd,
                    totalItems = totalItems,
                    items = itemsWithSaleId,
                    timestampMillis = now
                )
            }
        } catch (e: InsufficientStockTransactionException) {
            CompleteSaleResult.InsufficientStock(
                productName = e.productName,
                availableQuantity = e.availableQuantity,
                requestedQuantity = e.requestedQuantity
            )
        } catch (e: ProductMissingTransactionException) {
            CompleteSaleResult.Error("تعذر العثور على أحد المنتجات في المخزون")
        } catch (e: Exception) {
            CompleteSaleResult.Error("حدث خطأ أثناء حفظ عملية البيع: ${e.localizedMessage ?: ""}")
        }
    }

    suspend fun exportBackupJson(): String {
        val allProducts = productDao.getAllProductsOnce()
        val allSales = saleDao.getSalesWithItemsOnce()
        val lowStock = preferencesRepository?.getLowStockThresholdOnce()
            ?: PreferencesRepository.DEFAULT_LOW_STOCK_THRESHOLD
        val expiryDays = preferencesRepository?.getExpiryWarningDaysOnce()
            ?: PreferencesRepository.DEFAULT_EXPIRY_WARNING_DAYS

        return BackupManager.exportToJson(
            products = allProducts,
            sales = allSales,
            lowStockThreshold = lowStock,
            expiryWarningDays = expiryDays
        )
    }

    suspend fun importBackupJson(jsonString: String): ImportBackupResult {
        return try {
            val payload = BackupManager.parseFromJson(jsonString)
            database.withTransaction {
                saleDao.clearAllSales()
                productDao.clearAll()
                productDao.insertAll(payload.products)

                for (saleWithItems in payload.sales) {
                    val insertedSaleId = saleDao.insertSale(saleWithItems.sale.copy(id = 0L))
                    if (saleWithItems.items.isNotEmpty()) {
                        saleDao.insertSaleItems(
                            saleWithItems.items.map { it.copy(id = 0L, saleId = insertedSaleId) }
                        )
                    }
                }
            }
            preferencesRepository?.setLowStockThreshold(payload.lowStockThreshold)
            preferencesRepository?.setExpiryWarningDays(payload.expiryWarningDays)
            ImportBackupResult.Success(
                productsCount = payload.products.size,
                salesCount = payload.sales.size
            )
        } catch (e: Exception) {
            ImportBackupResult.Error(
                e.message ?: "تعذر قراءة ملف النسخة الاحتياطية"
            )
        }
    }
}
