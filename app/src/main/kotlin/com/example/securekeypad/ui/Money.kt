package com.example.securekeypad.ui

import java.math.BigDecimal
import java.util.Locale

fun formatMoney(cents: Long): String = String.format(Locale.US, "$%,.2f", cents / 100.0)

/** Null unless the text is an exact amount from 0.01 to 10,000.00. */
fun parseCents(text: String): Long? {
    val amount = text.toBigDecimalOrNull() ?: return null
    if (amount.scale() > 2 || amount <= BigDecimal.ZERO || amount > BigDecimal(10_000)) return null
    return amount.movePointRight(2).toLong()
}
