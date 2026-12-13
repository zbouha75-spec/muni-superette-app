package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CartLineInput
import com.example.data.CompleteSaleResult
import com.example.data.ImportBackupResult
import com.example.data.SaveProductResult
import com.example.data.ShopRepository
import com.example.data.local.MiniSuperetteDatabase
import com.example.util.ExpiryStatus
import com.example.util.Formatters
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: MiniSuperetteDatabase
    private lateinit var repository: ShopRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(
            context,
            MiniSuperetteDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = ShopRepository(database = database, preferencesRepository = null)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `app name matches mini superette in arabic`() {
        assertEquals("ميني سبيرات", context.getString(R.string.app_name))
    }

    @Test
    fun `prevent duplicate barcode across different products while allowing self edit`() = runTest {
        val first = repository.saveProduct(
            name = "حليب كونديا 1 لتر",
            barcode = "613000100001",
            priceDzd = 120.0,
            quantity = 20,
            expiryDateMillis = null,
            lowStockThreshold = 5
        )
        assertTrue(first is SaveProductResult.Success)
        val created = (first as SaveProductResult.Success).product

        val duplicate = repository.saveProduct(
            name = "منتج آخر",
            barcode = "613000100001",
            priceDzd = 90.0,
            quantity = 10,
            expiryDateMillis = null,
            lowStockThreshold = null
        )
        assertTrue(duplicate is SaveProductResult.DuplicateBarcode)

        val selfUpdate = repository.saveProduct(
            id = created.id,
            name = "حليب كونديا 1 لتر - محدث",
            barcode = "613000100001",
            priceDzd = 125.0,
            quantity = 25,
            expiryDateMillis = null,
            lowStockThreshold = 4
        )
        assertTrue(selfUpdate is SaveProductResult.Success)
        val fetched = repository.findProductByBarcode("613000100001")
        assertNotNull(fetched)
        assertEquals(125.0, fetched!!.priceDzd, 0.001)
        assertEquals(25, fetched.quantity)
    }

    @Test
    fun `atomic sale transaction deducts stock and records sale history`() = runTest {
        val p1 = (repository.saveProduct(
            name = "قهوة أرابيكا",
            barcode = "613111",
            priceDzd = 450.0,
            quantity = 10,
            expiryDateMillis = null,
            lowStockThreshold = null
        ) as SaveProductResult.Success).product

        val p2 = (repository.saveProduct(
            name = "سكر أبيض 1 كغ",
            barcode = "613222",
            priceDzd = 110.0,
            quantity = 4,
            expiryDateMillis = null,
            lowStockThreshold = null
        ) as SaveProductResult.Success).product

        val saleResult = repository.completeSale(
            listOf(
                CartLineInput(p1.id, 2),
                CartLineInput(p2.id, 3)
            )
        )
        assertTrue(saleResult is CompleteSaleResult.Success)
        val success = saleResult as CompleteSaleResult.Success
        assertEquals(1230.0, success.totalDzd, 0.001)
        assertEquals(5, success.totalItems)

        assertEquals(8, repository.findProductById(p1.id)!!.quantity)
        assertEquals(1, repository.findProductById(p2.id)!!.quantity)

        val history = repository.salesHistory.first()
        assertEquals(1, history.size)
        assertEquals(2, history.first().items.size)
        assertEquals(1230.0, history.first().sale.totalDzd, 0.001)
    }

    @Test
    fun `sale exceeding available stock rolls back entire transaction`() = runTest {
        val p1 = (repository.saveProduct(
            name = "زيت نباتي 2 لتر",
            barcode = "613333",
            priceDzd = 300.0,
            quantity = 5,
            expiryDateMillis = null,
            lowStockThreshold = null
        ) as SaveProductResult.Success).product

        val p2 = (repository.saveProduct(
            name = "طماطم مصبرة",
            barcode = "613444",
            priceDzd = 180.0,
            quantity = 2,
            expiryDateMillis = null,
            lowStockThreshold = null
        ) as SaveProductResult.Success).product

        val failedSale = repository.completeSale(
            listOf(
                CartLineInput(p1.id, 2),
                CartLineInput(p2.id, 3) // Exceeds available stock (2)
            )
        )
        assertTrue(failedSale is CompleteSaleResult.InsufficientStock)
        // Verify p1 stock was NOT deducted because transaction rolled back atomically
        assertEquals(5, repository.findProductById(p1.id)!!.quantity)
        assertEquals(2, repository.findProductById(p2.id)!!.quantity)
        assertTrue(repository.salesHistory.first().isEmpty())
    }

    @Test
    fun `backup export and import restores products and sales history offline`() = runTest {
        val p1 = (repository.saveProduct(
            name = "ياغورت طبيعي",
            barcode = "613555",
            priceDzd = 35.0,
            quantity = 12,
            expiryDateMillis = 1800000000000L,
            lowStockThreshold = 3
        ) as SaveProductResult.Success).product

        repository.completeSale(listOf(CartLineInput(p1.id, 4)))
        val json = repository.exportBackupJson()

        database.productDao().clearAll()
        database.saleDao().clearAllSales()
        assertNull(repository.findProductByBarcode("613555"))

        val importResult = repository.importBackupJson(json)
        assertTrue(importResult is ImportBackupResult.Success)
        val restoredProduct = repository.findProductByBarcode("613555")
        assertNotNull(restoredProduct)
        assertEquals(8, restoredProduct!!.quantity)
        assertEquals(1800000000000L, restoredProduct.expiryDateMillis)

        val restoredSales = repository.salesHistory.first()
        assertEquals(1, restoredSales.size)
        assertEquals(140.0, restoredSales.first().sale.totalDzd, 0.001)
    }

    @Test
    fun `expiry status and DZD formatting behave accurately`() {
        assertEquals("1 250 د.ج", Formatters.formatDzd(1250.0))
        assertEquals("95.5 د.ج", Formatters.formatDzd(95.5))

        val dayMs = 24L * 60L * 60L * 1000L
        val now = 1700000000000L
        assertEquals(ExpiryStatus.EXPIRED, Formatters.evaluateExpiryStatus(now - 2 * dayMs, 14, now))
        assertEquals(ExpiryStatus.EXPIRING_SOON, Formatters.evaluateExpiryStatus(now + 5 * dayMs, 14, now))
        assertEquals(ExpiryStatus.VALID, Formatters.evaluateExpiryStatus(now + 30 * dayMs, 14, now))
        assertEquals(ExpiryStatus.NONE, Formatters.evaluateExpiryStatus(null, 14, now))
    }
}
