package io.github.camitr.myfinance

/** What a new install starts with: common accounts and categories, and no entries. */
fun sampleSetup(): Snapshot {
    val accounts = listOf("Cash" to "Cash", "Bank account" to "Bank accounts", "Credit card" to "Credit cards",
        "Mobile wallet" to "Wallets", "Investments" to "Investments", "Loan" to "Loans")
    val expenses = listOf("Food", "Groceries", "Transport", "Fuel", "Rent", "Electricity", "Mobile & Internet", "Shopping",
        "Health", "Education", "Entertainment", "Travel", "Gifts", "Other")
    val income = listOf("Salary", "Interest", "Other income")
    return Snapshot(
        accounts.mapIndexed { i, (name, group) -> Account(i + 1L, name, group) },
        (expenses.map { it to Kind.EXPENSE } + income.map { it to Kind.INCOME })
            .mapIndexed { i, (name, kind) -> Category(i + 1L, null, name, kind, false) },
        emptyList(),
    )
}
