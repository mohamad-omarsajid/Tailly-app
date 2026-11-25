package com.umar.tailly.ui.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Today's date that moves on at midnight while a screen stays open, so "Overdue", "Today" and this
 * month's totals don't stay on yesterday until the screen is reopened.
 */
object Today {
    val flow: Flow<LocalDate> = flow {
        while (true) {
            val now = LocalDateTime.now()
            emit(now.toLocalDate())
            val midnight = now.toLocalDate().plusDays(1).atStartOfDay()
            // A second past midnight, so the new date is certainly there
            delay(Duration.between(now, midnight).toMillis() + 1_000)
        }
    }.distinctUntilChanged()
}
