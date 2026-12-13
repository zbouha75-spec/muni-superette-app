package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ProductEntity
import com.example.ui.InventoryFilter
import com.example.ui.InventorySummary
import com.example.util.ExpiryStatus
import com.example.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    products: List<ProductEntity>,
    summary: InventorySummary,
    searchQuery: String,
    selectedFilter: InventoryFilter,
    globalLowStockThreshold: Int,
    expiryWarningDays: Int,
    onSearchQueryChange: (String) -> Unit,
    onScanForSearch: () -> Unit,
    onFilterSelected: (InventoryFilter) -> Unit,
    onAddProductClick: () -> Unit,
    onEditProductClick: (ProductEntity) -> Unit,
    onDeleteProductClick: (ProductEntity) -> Unit,
    onOpenSettingsBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "إدارة المخزون",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "ميني سبيرات • يعمل دون إنترنت",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSettingsBackup,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_settings_backup_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SettingsBackupRestore,
                            contentDescription = "إعدادات التنبيه والنسخ الاحتياطي"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddProductClick,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("إضافة منتج") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_product_fab")
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Spacer(Modifier.height(2.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("ابحث باسم المنتج أو رقم الباركود...") },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = "مسح البحث")
                            }
                        }
                        IconButton(
                            onClick = onScanForSearch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("inventory_scan_search_button")
                        ) {
                            Icon(
                                Icons.Default.QrCodeScanner,
                                contentDescription = "بحث بمسح الباركود",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inventory_search_input")
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = selectedFilter == InventoryFilter.ALL,
                        onClick = { onFilterSelected(InventoryFilter.ALL) },
                        label = { Text("الكل (${summary.totalProducts})") },
                        modifier = Modifier.testTag("filter_all_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == InventoryFilter.LOW_STOCK,
                        onClick = { onFilterSelected(InventoryFilter.LOW_STOCK) },
                        label = { Text("مخزون منخفض (${summary.lowStockCount})") },
                        leadingIcon = if (summary.lowStockCount > 0) {
                            {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                        ),
                        modifier = Modifier.testTag("filter_low_stock_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = selectedFilter == InventoryFilter.EXPIRY_ALERT,
                        onClick = { onFilterSelected(InventoryFilter.EXPIRY_ALERT) },
                        label = { Text("تنبيه الصلاحية (${summary.expiryAlertCount})") },
                        leadingIcon = if (summary.expiryAlertCount > 0) {
                            {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.testTag("filter_expiry_chip")
                    )
                }
            }

            if (products.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inventory2,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        )
                        Text(
                            text = if (searchQuery.isNotBlank() || selectedFilter != InventoryFilter.ALL) {
                                "لا توجد منتجات مطابقة لخيارات البحث"
                            } else {
                                "المخزون فارغ حاليًا"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (searchQuery.isNotBlank() || selectedFilter != InventoryFilter.ALL) {
                                "جرّب مسح نص البحث أو اختيار تبويب الكل"
                            } else {
                                "اضغط على زر «إضافة منتج» لتسجيل منتجات المحل والبدء في البيع بالباركود"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(products, key = { it.id }) { product ->
                        ProductInventoryCard(
                            product = product,
                            globalLowStockThreshold = globalLowStockThreshold,
                            expiryWarningDays = expiryWarningDays,
                            onEdit = { onEditProductClick(product) },
                            onDelete = { onDeleteProductClick(product) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductInventoryCard(
    product: ProductEntity,
    globalLowStockThreshold: Int,
    expiryWarningDays: Int,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val threshold = product.lowStockThreshold ?: globalLowStockThreshold
    val isOutOfStock = product.quantity <= 0
    val isLowStock = product.quantity in 1..threshold
    val expiryStatus = Formatters.evaluateExpiryStatus(product.expiryDateMillis, expiryWarningDays)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("product_card_${product.barcode}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "باركود: ${product.barcode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = Formatters.formatDzd(product.priceDzd),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    val qtyBg = when {
                        isOutOfStock -> MaterialTheme.colorScheme.errorContainer
                        isLowStock -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val qtyFg = when {
                        isOutOfStock -> MaterialTheme.colorScheme.onErrorContainer
                        isLowStock -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val qtyLabel = when {
                        isOutOfStock -> "نفد المخزون (0)"
                        isLowStock -> "مخزون منخفض: ${product.quantity}"
                        else -> "الكمية: ${product.quantity}"
                    }
                    Surface(color = qtyBg, shape = MaterialTheme.shapes.extraSmall) {
                        Text(
                            text = qtyLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = qtyFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (product.expiryDateMillis != null) {
                        val (expBg, expFg, expText) = when (expiryStatus) {
                            ExpiryStatus.EXPIRED -> Triple(
                                MaterialTheme.colorScheme.errorContainer,
                                MaterialTheme.colorScheme.onErrorContainer,
                                "منتهي: ${Formatters.formatDate(product.expiryDateMillis)}"
                            )
                            ExpiryStatus.EXPIRING_SOON -> {
                                val days = Formatters.daysUntilExpiry(product.expiryDateMillis)
                                Triple(
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                    MaterialTheme.colorScheme.onTertiaryContainer,
                                    if (days == 0L) "ينتهي اليوم" else "صلاحية: $days ي"
                                )
                            }
                            else -> Triple(
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.onSecondaryContainer,
                                Formatters.formatDate(product.expiryDateMillis)
                            )
                        }
                        Surface(color = expBg, shape = MaterialTheme.shapes.extraSmall) {
                            Text(
                                text = expText,
                                style = MaterialTheme.typography.labelMedium,
                                color = expFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_product_${product.barcode}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "تعديل ${product.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_product_${product.barcode}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "حذف ${product.name}",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
