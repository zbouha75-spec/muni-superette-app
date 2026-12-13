package com.example.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

enum class ExpiryStatus {
    NONE,
    VALID,
    EXPIRING_SOON,
    EXPIRED
}

object Formatters {
    private val westernSymbols = DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = ' '
        decimalSeparator = '.'
    }
    private val integerDzdFormat = DecimalFormat("#,##0", westernSymbols)
    private val decimalDzdFormat = DecimalFormat("#,##0.##", westernSymbols)

    fun formatDzd(amount: Double): String {
        val roundedTwoDecimals = (amount * 100.0).roundToLong() / 100.0
        val numberPart = if (roundedTwoDecimals % 1.0 == 0.0) {
            integerDzdFormat.format(roundedTwoDecimals.toLong())
        } else {
            decimalDzdFormat.format(roundedTwoDecimals)
        }
        return "$numberPart د.ج"
    }

    fun formatDate(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.US)
        return sdf.format(Date(millis))
    }

    fun formatDateTime(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US)
        return sdf.format(Date(millis))
    }

    fun evaluateExpiryStatus(
        expiryDateMillis: Long?,
        warningDays: Int,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): ExpiryStatus {
        if (expiryDateMillis == null) return ExpiryStatus.NONE

        val todayStart = startOfDayMillis(referenceTimeMillis)
        val expiryStart = startOfDayMillis(expiryDateMillis)
        val warningCutoff = todayStart + warningDays * MILLIS_PER_DAY

        return when {
            expiryStart < todayStart -> ExpiryStatus.EXPIRED
            expiryStart <= warningCutoff -> ExpiryStatus.EXPIRING_SOON
            else -> ExpiryStatus.VALID
        }
    }

    fun daysUntilExpiry(
        expiryDateMillis: Long,
        referenceTimeMillis: Long = System.currentTimeMillis()
    ): Long {
        val todayStart = startOfDayMillis(referenceTimeMillis)
        val expiryStart = startOfDayMillis(expiryDateMillis)
        return (expiryStart - todayStart) / MILLIS_PER_DAY
    }

    private fun startOfDayMillis(millis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
}
