package com.umar.tailly.data.money

import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType

/** Everything that can be wrong with an entry before saving it. */
enum class EntryProblem {
    AMOUNT_NOT_POSITIVE,
    AMOUNT_TOO_LARGE,
    CATEGORY_MISSING,       // income and expenses need a category
    PERSON_MISSING,         // lending, borrowing and repayments need a person
    DEBT_MISSING,           // repayments must belong to a debt
    TRANSFER_TARGET_INVALID // a transfer needs a different "to" account
}

/**
 * Checks an entry BEFORE it's saved, so bad data never reaches the database.
 * Returns an empty list when everything is fine.
 */
object EntryRules {

    /** Rs 10 crore. Anything bigger is almost certainly a typo (an extra zero or two). */
    const val MAX_AMOUNT_PAISA = 10_000_000_000L

    fun check(entry: Entry): List<EntryProblem> {
        val problems = mutableListOf<EntryProblem>()

        if (entry.amountPaisa <= 0) problems += EntryProblem.AMOUNT_NOT_POSITIVE
        if (entry.amountPaisa > MAX_AMOUNT_PAISA) problems += EntryProblem.AMOUNT_TOO_LARGE

        when (entry.type) {
            EntryType.INCOME, EntryType.EXPENSE ->
                if (entry.categoryId == null) problems += EntryProblem.CATEGORY_MISSING

            EntryType.LENT, EntryType.BORROWED ->
                if (entry.personId == null) problems += EntryProblem.PERSON_MISSING

            EntryType.GOT_BACK, EntryType.PAID_BACK -> {
                if (entry.personId == null) problems += EntryProblem.PERSON_MISSING
                if (entry.debtId == null) problems += EntryProblem.DEBT_MISSING
            }

            EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT -> {}

            EntryType.TRANSFER ->
                if (entry.toAccountId == null || entry.toAccountId == entry.accountId) {
                    problems += EntryProblem.TRANSFER_TARGET_INVALID
                }
        }
        return problems
    }
}
