package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "mini_superette_settings")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val LOW_STOCK_THRESHOLD = intPreferencesKey("low_stock_threshold")
        val EXPIRY_WARNING_DAYS = intPreferencesKey("expiry_warning_days")
    }

    val lowStockThreshold: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[Keys.LOW_STOCK_THRESHOLD] ?: DEFAULT_LOW_STOCK_THRESHOLD
    }

    val expiryWarningDays: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[Keys.EXPIRY_WARNING_DAYS] ?: DEFAULT_EXPIRY_WARNING_DAYS
    }

    suspend fun getLowStockThresholdOnce(): Int = lowStockThreshold.first()

    suspend fun getExpiryWarningDaysOnce(): Int = expiryWarningDays.first()

    suspend fun setLowStockThreshold(threshold: Int) {
        val safeValue = threshold.coerceIn(0, 10000)
        context.dataStore.edit { prefs ->
            prefs[Keys.LOW_STOCK_THRESHOLD] = safeValue
        }
    }

    suspend fun setExpiryWarningDays(days: Int) {
        val safeValue = days.coerceIn(1, 365)
        context.dataStore.edit { prefs ->
            prefs[Keys.EXPIRY_WARNING_DAYS] = safeValue
        }
    }

    companion object {
        const val DEFAULT_LOW_STOCK_THRESHOLD = 5
        const val DEFAULT_EXPIRY_WARNING_DAYS = 14
    }
}
