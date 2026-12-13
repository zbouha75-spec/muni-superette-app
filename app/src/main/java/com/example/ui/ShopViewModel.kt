package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CartLineInput
import com.example.data.CompleteSaleResult
import com.example.data.ImportBackupResult
import com.example.data.SaveProductResult
import com.example.data.ShopRepository
import com.example.data.local.MiniSuperetteDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.local.ProductEntity
import com.example.data.local.SaleItemEntity
import com.example.data.local.SaleWithItems
import com.example.util.ExpiryStatus
import com.example.util.Formatters
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab {
    POS,
    INVENTORY
}

enum class InventoryFilter {
    ALL,
    LOW_STOCK,
    EXPIRY_ALERT
}

data class PosCartItem(
    val product: ProductEntity,
    val quantity: Int
) {
    val lineTotalDzd: Double get() = product.priceDzd * quantity
}

sealed class LastScanFeedback {
    data class Found(val product: ProductEntity, val addedToCart: Boolean, val warning: String? = null) : LastScanFeedback()
    data class NotFound(val barcode: String) : LastScanFeedback()
}

data class CompletedReceipt(
    val saleId: Long,
    val timestampMillis: Long,
    val totalDzd: Double,
    val totalItems: Int,
    val items: List<SaleItemEntity>
)

data class ProductFormState(
    val editingId: Long = 0L,
    val name: String = "",
    val barcode: String = "",
    val priceText: String = "",
    val quantityText: String = "",
    val expiryDateMillis: Long? = null,
    val customLowStockText: String = "",
    val errorMessage: String? = null,
    val addToCartAfterSave: Boolean = false
)

data class InventorySummary(
    val totalProducts: Int = 0,
    val lowStockCount: Int = 0,
    val expiryAlertCount: Int = 0
)

class ShopViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: ShopRepository = ShopRepository(
        MiniSuperetteDatabase.getInstance(application),
        PreferencesRepository(application)
    ),
    private val preferencesRepository: PreferencesRepository = PreferencesRepository(application)
) : AndroidViewModel(application) {

    private val _selectedTab = MutableStateFlow(MainTab.POS)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _inventoryFilter = MutableStateFlow(InventoryFilter.ALL)
    val inventoryFilter: StateFlow<InventoryFilter> = _inventoryFilter.asStateFlow()

    val lowStockThreshold: StateFlow<Int> = preferencesRepository.lowStockThreshold
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PreferencesRepository.DEFAULT_LOW_STOCK_THRESHOLD
        )

    val expiryWarningDays: StateFlow<Int> = preferencesRepository.expiryWarningDays
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PreferencesRepository.DEFAULT_EXPIRY_WARNING_DAYS
        )

    val allProducts: StateFlow<List<ProductEntity>> = repository.products
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val salesHistory: StateFlow<List<SaleWithItems>> = repository.salesHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val inventorySummary: StateFlow<InventorySummary> = combine(
        allProducts,
        lowStockThreshold,
        expiryWarningDays
    ) { products, globalThreshold, warningDays ->
        val lowStock = products.count { product ->
            val threshold = product.lowStockThreshold ?: globalThreshold
            product.quantity <= threshold
        }
        val expiryAlerts = products.count { product ->
            val status = Formatters.evaluateExpiryStatus(product.expiryDateMillis, warningDays)
            status == ExpiryStatus.EXPIRED || status == ExpiryStatus.EXPIRING_SOON
        }
        InventorySummary(
            totalProducts = products.size,
            lowStockCount = lowStock,
            expiryAlertCount = expiryAlerts
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = InventorySummary()
    )

    val filteredProducts: StateFlow<List<ProductEntity>> = combine(
        allProducts,
        searchQuery,
        inventoryFilter,
        lowStockThreshold,
        expiryWarningDays
    ) { products, query, filter, globalThreshold, warningDays ->
        val cleanedQuery = query.trim().lowercase()
        products.filter { product ->
            val matchesQuery = cleanedQuery.isEmpty() ||
                product.name.lowercase().contains(cleanedQuery) ||
                product.barcode.lowercase().contains(cleanedQuery)

            val matchesFilter = when (filter) {
                InventoryFilter.ALL -> true
                InventoryFilter.LOW_STOCK -> {
                    val threshold = product.lowStockThreshold ?: globalThreshold
                    product.quantity <= threshold
                }
                InventoryFilter.EXPIRY_ALERT -> {
                    val status = Formatters.evaluateExpiryStatus(product.expiryDateMillis, warningDays)
                    status == ExpiryStatus.EXPIRED || status == ExpiryStatus.EXPIRING_SOON
                }
            }
            matchesQuery && matchesFilter
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _rawCartQuantities = MutableStateFlow<Map<Long, Int>>(emptyMap())

    val cartItems: StateFlow<List<PosCartItem>> = combine(
        allProducts,
        _rawCartQuantities
    ) { products, qtyMap ->
        val productsById = products.associateBy { it.id }
        qtyMap.entries.mapNotNull { (productId, qty) ->
            val product = productsById[productId] ?: return@mapNotNull null
            if (qty <= 0) null else PosCartItem(product = product, quantity = qty)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val cartTotalDzd: StateFlow<Double> = cartItems
        .combine(MutableStateFlow(Unit)) { items, _ ->
            items.sumOf { it.lineTotalDzd }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    private val _manualBarcodeInput = MutableStateFlow("")
    val manualBarcodeInput: StateFlow<String> = _manualBarcodeInput.asStateFlow()

    private val _lastScanFeedback = MutableStateFlow<LastScanFeedback?>(null)
    val lastScanFeedback: StateFlow<LastScanFeedback?> = _lastScanFeedback.asStateFlow()

    private val _productFormState = MutableStateFlow<ProductFormState?>(null)
    val productFormState: StateFlow<ProductFormState?> = _productFormState.asStateFlow()

    private val _completedReceipt = MutableStateFlow<CompletedReceipt?>(null)
    val completedReceipt: StateFlow<CompletedReceipt?> = _completedReceipt.asStateFlow()

    private val _isProcessingSale = MutableStateFlow(false)
    val isProcessingSale: StateFlow<Boolean> = _isProcessingSale.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    fun selectTab(tab: MainTab) {
        _selectedTab.value = tab
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectInventoryFilter(filter: InventoryFilter) {
        _inventoryFilter.value = filter
    }

    fun updateManualBarcodeInput(input: String) {
        _manualBarcodeInput.value = input
    }

    fun openAddProductForm(prefilledBarcode: String = "", addToCartAfterSave: Boolean = false) {
        _productFormState.value = ProductFormState(
            barcode = prefilledBarcode,
            addToCartAfterSave = addToCartAfterSave
        )
    }

    fun openEditProductForm(product: ProductEntity) {
        val priceStr = if (product.priceDzd % 1.0 == 0.0) {
            product.priceDzd.toLong().toString()
        } else {
            product.priceDzd.toString()
        }
        _productFormState.value = ProductFormState(
            editingId = product.id,
            name = product.name,
            barcode = product.barcode,
            priceText = priceStr,
            quantityText = product.quantity.toString(),
            expiryDateMillis = product.expiryDateMillis,
            customLowStockText = product.lowStockThreshold?.toString() ?: ""
        )
    }

    fun updateProductForm(transform: (ProductFormState) -> ProductFormState) {
        _productFormState.update { current ->
            current?.let { transform(it).copy(errorMessage = null) }
        }
    }

    fun dismissProductForm() {
        _productFormState.value = null
    }

    fun saveProductFromForm() {
        val form = _productFormState.value ?: return
        val normalizedPrice = form.priceText.trim().replace(',', '.')
        val parsedPrice = normalizedPrice.toDoubleOrNull()
        if (parsedPrice == null || parsedPrice < 0.0) {
            _productFormState.value = form.copy(errorMessage = "يرجى إدخال سعر بيع صحيح")
            return
        }
        val parsedQuantity = form.quantityText.trim().toIntOrNull()
        if (parsedQuantity == null || parsedQuantity < 0) {
            _productFormState.value = form.copy(errorMessage = "يرجى إدخال كمية صحيحة (0 أو أكثر)")
            return
        }
        val parsedCustomThreshold = if (form.customLowStockText.isBlank()) {
            null
        } else {
            val t = form.customLowStockText.trim().toIntOrNull()
            if (t == null || t < 0) {
                _productFormState.value = form.copy(errorMessage = "حد التنبيه يجب أن يكون رقمًا صحيحًا")
                return
            }
            t
        }

        viewModelScope.launch {
            when (
                val result = repository.saveProduct(
                    id = form.editingId,
                    name = form.name,
                    barcode = form.barcode,
                    priceDzd = parsedPrice,
                    quantity = parsedQuantity,
                    expiryDateMillis = form.expiryDateMillis,
                    lowStockThreshold = parsedCustomThreshold
                )
            ) {
                is SaveProductResult.Success -> {
                    _productFormState.value = null
                    _snackbarEvents.tryEmit(
                        if (form.editingId == 0L) "تمت إضافة المنتج: ${result.product.name}"
                        else "تم تحديث بيانات المنتج: ${result.product.name}"
                    )
                    if (form.addToCartAfterSave) {
                        addProductToCart(result.product)
                    }
                }
                is SaveProductResult.DuplicateBarcode -> {
                    _productFormState.value = form.copy(
                        errorMessage = "رقم الباركود مستخدم بالفعل للمنتج: ${result.existingProductName}"
                    )
                }
                is SaveProductResult.ValidationError -> {
                    _productFormState.value = form.copy(errorMessage = result.message)
                }
            }
        }
    }

    fun deleteProduct(product: ProductEntity) {
        viewModelScope.launch {
            repository.deleteProduct(product.id)
            _rawCartQuantities.update { it - product.id }
            _snackbarEvents.tryEmit("تم حذف المنتج: ${product.name}")
        }
    }

    fun onBarcodeScannedForPos(rawBarcode: String) {
        val cleaned = rawBarcode.trim()
        if (cleaned.isEmpty()) return

        viewModelScope.launch {
            val product = repository.findProductByBarcode(cleaned)
            if (product == null) {
                _lastScanFeedback.value = LastScanFeedback.NotFound(cleaned)
            } else {
                addProductToCart(product)
                _manualBarcodeInput.value = ""
            }
        }
    }

    fun addProductToCart(product: ProductEntity) {
        val currentQty = _rawCartQuantities.value[product.id] ?: 0
        when {
            product.quantity <= 0 -> {
                _lastScanFeedback.value = LastScanFeedback.Found(
                    product = product,
                    addedToCart = false,
                    warning = "المنتج غير متوفر في المخزون (الكمية = 0)"
                )
            }
            currentQty + 1 > product.quantity -> {
                _lastScanFeedback.value = LastScanFeedback.Found(
                    product = product,
                    addedToCart = false,
                    warning = "لا يمكن تجاوز الكمية المتوفرة في المخزون (${product.quantity})"
                )
            }
            else -> {
                _rawCartQuantities.update { map ->
                    map + (product.id to (currentQty + 1))
                }
                _lastScanFeedback.value = LastScanFeedback.Found(
                    product = product,
                    addedToCart = true,
                    warning = null
                )
            }
        }
    }

    fun incrementCartItem(productId: Long) {
        val product = allProducts.value.find { it.id == productId } ?: return
        val currentQty = _rawCartQuantities.value[productId] ?: 0
        if (currentQty + 1 > product.quantity) {
            _snackbarEvents.tryEmit("الكمية المطلوبة أكبر من المتوفر (${product.quantity} فقط)")
            return
        }
        _rawCartQuantities.update { it + (productId to (currentQty + 1)) }
    }

    fun decrementCartItem(productId: Long) {
        val currentQty = _rawCartQuantities.value[productId] ?: return
        if (currentQty <= 1) {
            _rawCartQuantities.update { it - productId }
        } else {
            _rawCartQuantities.update { it + (productId to (currentQty - 1)) }
        }
    }

    fun removeCartItem(productId: Long) {
        _rawCartQuantities.update { it - productId }
    }

    fun startNewSale() {
        _rawCartQuantities.value = emptyMap()
        _lastScanFeedback.value = null
        _manualBarcodeInput.value = ""
    }

    fun dismissLastScanFeedback() {
        _lastScanFeedback.value = null
    }

    fun confirmSale() {
        val currentCart = cartItems.value
        if (currentCart.isEmpty() || _isProcessingSale.value) return

        viewModelScope.launch {
            _isProcessingSale.value = true
            val lines = currentCart.map { CartLineInput(it.product.id, it.quantity) }
            when (val result = repository.completeSale(lines)) {
                is CompleteSaleResult.Success -> {
                    _rawCartQuantities.value = emptyMap()
                    _lastScanFeedback.value = null
                    _manualBarcodeInput.value = ""
                    _completedReceipt.value = CompletedReceipt(
                        saleId = result.saleId,
                        timestampMillis = result.timestampMillis,
                        totalDzd = result.totalDzd,
                        totalItems = result.totalItems,
                        items = result.items
                    )
                }
                is CompleteSaleResult.InsufficientStock -> {
                    _snackbarEvents.tryEmit(
                        "المخزون غير كافٍ للمنتج «${result.productName}» (المتوفر: ${result.availableQuantity}، المطلوب: ${result.requestedQuantity})"
                    )
                }
                is CompleteSaleResult.Error -> {
                    _snackbarEvents.tryEmit(result.message)
                }
            }
            _isProcessingSale.value = false
        }
    }

    fun dismissCompletedReceipt() {
        _completedReceipt.value = null
    }

    fun setLowStockThreshold(threshold: Int) {
        viewModelScope.launch {
            preferencesRepository.setLowStockThreshold(threshold)
            _snackbarEvents.tryEmit("تم تحديث حد تنبيه المخزون إلى $threshold")
        }
    }

    fun setExpiryWarningDays(days: Int) {
        viewModelScope.launch {
            preferencesRepository.setExpiryWarningDays(days)
            _snackbarEvents.tryEmit("تم تحديث تنبيه الصلاحية إلى $days يومًا")
        }
    }

    suspend fun generateBackupJson(): String {
        return repository.exportBackupJson()
    }

    fun restoreBackupJson(jsonContent: String) {
        viewModelScope.launch {
            when (val result = repository.importBackupJson(jsonContent)) {
                is ImportBackupResult.Success -> {
                    _rawCartQuantities.value = emptyMap()
                    _lastScanFeedback.value = null
                    _snackbarEvents.tryEmit(
                        "تم استيراد النسخة الاحتياطية: ${result.productsCount} منتج و ${result.salesCount} فاتورة"
                    )
                }
                is ImportBackupResult.Error -> {
                    _snackbarEvents.tryEmit(result.message)
                }
            }
        }
    }
}
