package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.ProductEntity
import com.example.ui.MainTab
import com.example.ui.ShopViewModel
import com.example.ui.components.CompletedReceiptDialog
import com.example.ui.components.DeleteProductDialog
import com.example.ui.components.ProductFormSheet
import com.example.ui.components.SalesHistorySheet
import com.example.ui.components.SettingsAndBackupSheet
import com.example.ui.scanner.BarcodeScannerDialog
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.PosScreen
import com.example.ui.theme.MiniSuperetteTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ScannerPurpose {
    POS_SALE,
    INVENTORY_SEARCH,
    PRODUCT_FORM_BARCODE
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MiniSuperetteTheme {
                MiniSuperetteApp()
            }
        }
    }
}

@Composable
fun MiniSuperetteApp(
    viewModel: ShopViewModel = viewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val allProducts by viewModel.allProducts.collectAsStateWithLifecycle()
    val filteredProducts by viewModel.filteredProducts.collectAsStateWithLifecycle()
    val inventorySummary by viewModel.inventorySummary.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val inventoryFilter by viewModel.inventoryFilter.collectAsStateWithLifecycle()
    val lowStockThreshold by viewModel.lowStockThreshold.collectAsStateWithLifecycle()
    val expiryWarningDays by viewModel.expiryWarningDays.collectAsStateWithLifecycle()

    val cartItems by viewModel.cartItems.collectAsStateWithLifecycle()
    val cartTotalDzd by viewModel.cartTotalDzd.collectAsStateWithLifecycle()
    val manualBarcodeInput by viewModel.manualBarcodeInput.collectAsStateWithLifecycle()
    val lastScanFeedback by viewModel.lastScanFeedback.collectAsStateWithLifecycle()
    val salesHistory by viewModel.salesHistory.collectAsStateWithLifecycle()
    val productFormState by viewModel.productFormState.collectAsStateWithLifecycle()
    val completedReceipt by viewModel.completedReceipt.collectAsStateWithLifecycle()
    val isProcessingSale by viewModel.isProcessingSale.collectAsStateWithLifecycle()

    var activeScannerPurpose by remember { mutableStateOf<ScannerPurpose?>(null) }
    var productPendingDelete by remember { mutableStateOf<ProductEntity?>(null) }
    var showSettingsBackupSheet by remember { mutableStateOf(false) }
    var showSalesHistorySheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    if (selectedTab == MainTab.INVENTORY) {
        BackHandler {
            viewModel.selectTab(MainTab.POS)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    val json = viewModel.generateBackupJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("تعذر فتح الملف للكتابة")
                    }
                    snackbarHostState.showSnackbar("تم حفظ النسخة الاحتياطية بنجاح")
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar("فشل تصدير النسخة الاحتياطية: ${e.localizedMessage ?: ""}")
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: error("تعذر قراءة الملف")
                    }
                    viewModel.restoreBackupJson(content)
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar("تعذر فتح ملف النسخة الاحتياطية")
                }
            }
        }
    }

    val alertBadgeCount = inventorySummary.lowStockCount + inventorySummary.expiryAlertCount

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == MainTab.POS,
                    onClick = { viewModel.selectTab(MainTab.POS) },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == MainTab.POS) {
                                Icons.Filled.QrCodeScanner
                            } else {
                                Icons.Outlined.QrCodeScanner
                            },
                            contentDescription = "البيع بالباركود"
                        )
                    },
                    label = { Text("البيع بالباركود") },
                    modifier = Modifier.testTag("nav_tab_pos")
                )
                NavigationBarItem(
                    selected = selectedTab == MainTab.INVENTORY,
                    onClick = { viewModel.selectTab(MainTab.INVENTORY) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (alertBadgeCount > 0) {
                                    Badge { Text(alertBadgeCount.toString()) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (selectedTab == MainTab.INVENTORY) {
                                    Icons.Filled.Inventory2
                                } else {
                                    Icons.Outlined.Inventory2
                                },
                                contentDescription = "المخزون"
                            )
                        }
                    },
                    label = { Text("المخزون") },
                    modifier = Modifier.testTag("nav_tab_inventory")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                MainTab.POS -> {
                    PosScreen(
                        cartItems = cartItems,
                        cartTotalDzd = cartTotalDzd,
                        manualBarcodeInput = manualBarcodeInput,
                        lastScanFeedback = lastScanFeedback,
                        salesCount = salesHistory.size,
                        isProcessingSale = isProcessingSale,
                        onManualBarcodeInputChange = viewModel::updateManualBarcodeInput,
                        onLookupBarcode = viewModel::onBarcodeScannedForPos,
                        onOpenCameraScanner = { activeScannerPurpose = ScannerPurpose.POS_SALE },
                        onAddMissingProductToInventory = { barcode ->
                            viewModel.openAddProductForm(
                                prefilledBarcode = barcode,
                                addToCartAfterSave = true
                            )
                        },
                        onDismissFeedback = viewModel::dismissLastScanFeedback,
                        onIncrementItem = viewModel::incrementCartItem,
                        onDecrementItem = viewModel::decrementCartItem,
                        onRemoveItem = viewModel::removeCartItem,
                        onConfirmSale = viewModel::confirmSale,
                        onNewSale = viewModel::startNewSale,
                        onOpenSalesHistory = { showSalesHistorySheet = true }
                    )
                }

                MainTab.INVENTORY -> {
                    InventoryScreen(
                        products = filteredProducts,
                        summary = inventorySummary,
                        searchQuery = searchQuery,
                        selectedFilter = inventoryFilter,
                        globalLowStockThreshold = lowStockThreshold,
                        expiryWarningDays = expiryWarningDays,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onScanForSearch = { activeScannerPurpose = ScannerPurpose.INVENTORY_SEARCH },
                        onFilterSelected = viewModel::selectInventoryFilter,
                        onAddProductClick = { viewModel.openAddProductForm() },
                        onEditProductClick = { viewModel.openEditProductForm(it) },
                        onDeleteProductClick = { productPendingDelete = it },
                        onOpenSettingsBackup = { showSettingsBackupSheet = true }
                    )
                }
            }
        }
    }

    productFormState?.let { form ->
        ProductFormSheet(
            state = form,
            globalThreshold = lowStockThreshold,
            onUpdate = viewModel::updateProductForm,
            onRequestBarcodeScan = { activeScannerPurpose = ScannerPurpose.PRODUCT_FORM_BARCODE },
            onSave = viewModel::saveProductFromForm,
            onDismiss = viewModel::dismissProductForm
        )
    }

    productPendingDelete?.let { product ->
        DeleteProductDialog(
            product = product,
            onConfirm = {
                viewModel.deleteProduct(product)
                productPendingDelete = null
            },
            onDismiss = { productPendingDelete = null }
        )
    }

    if (showSettingsBackupSheet) {
        SettingsAndBackupSheet(
            lowStockThreshold = lowStockThreshold,
            expiryWarningDays = expiryWarningDays,
            productsCount = allProducts.size,
            salesCount = salesHistory.size,
            onUpdateLowStockThreshold = viewModel::setLowStockThreshold,
            onUpdateExpiryWarningDays = viewModel::setExpiryWarningDays,
            onExportBackup = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportBackupLauncher.launch("mini_superette_backup_$stamp.json")
            },
            onImportBackup = {
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onDismiss = { showSettingsBackupSheet = false }
        )
    }

    if (showSalesHistorySheet) {
        SalesHistorySheet(
            sales = salesHistory,
            onDismiss = { showSalesHistorySheet = false }
        )
    }

    completedReceipt?.let { receipt ->
        CompletedReceiptDialog(
            receipt = receipt,
            onNewSale = viewModel::dismissCompletedReceipt
        )
    }

    activeScannerPurpose?.let { purpose ->
        val scannerTitle = when (purpose) {
            ScannerPurpose.POS_SALE -> "مسح باركود المنتج للبيع"
            ScannerPurpose.INVENTORY_SEARCH -> "مسح الباركود للبحث في المخزون"
            ScannerPurpose.PRODUCT_FORM_BARCODE -> "مسح باركود المنتج الجديد"
        }
        BarcodeScannerDialog(
            title = scannerTitle,
            onBarcodeDetected = { detectedBarcode ->
                activeScannerPurpose = null
                when (purpose) {
                    ScannerPurpose.POS_SALE -> viewModel.onBarcodeScannedForPos(detectedBarcode)
                    ScannerPurpose.INVENTORY_SEARCH -> viewModel.updateSearchQuery(detectedBarcode)
                    ScannerPurpose.PRODUCT_FORM_BARCODE -> {
                        viewModel.updateProductForm { it.copy(barcode = detectedBarcode) }
                    }
                }
            },
            onDismiss = { activeScannerPurpose = null }
        )
    }
}
