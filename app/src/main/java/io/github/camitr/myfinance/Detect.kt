package io.github.camitr.myfinance

/** What a bank message says about money that was spent. [ending] is the last digits of the account or card, or a name standing for it. */
data class Payment(val paise: Long, val payee: String, val ending: String, val ref: String, val bank: String, val card: Boolean)

private const val MONEY = """(?:\brs\.?|\binr|₹)\s*([\d,]+(?:\.\d+)?)"""
private val AMOUNT = Regex(MONEY, RegexOption.IGNORE_CASE)

/** The amount and the word for spending must belong together, or offers and news would look like payments. */
private val SPENT = Regex("""$MONEY\s*(?:has been |was |is )?(?:debited|spent|paid|sent|withdrawn|transferred)|""" +
    """(?:debited|spent|paid|sent|withdrawn|transferred|payment of|purchase of|txn of|transaction of|debited (?:by|with|for)|\bdebit|nach debit towards [^\n]{2,60}? for|debit by nach of)\s*$MONEY""", RegexOption.IGNORE_CASE)

/** Codes, things that did not happen or have not happened yet, and money coming in. */
private val IGNORE = Regex("""\botp\b|one.?time password|verification code|\bfailed\b|declined|unsuccessful|not processed|requested|\brequest from\b|""" +
    """will be|to be debited|shall be|\bis due\b|\bdue (?:on|date)\b|amount due|overdue|has been generated|is generated|""" +
    """refund|revers(?:ed|al)|cashback|\b(?:paid|sent|transferred) you\b|received|credited to your|is credited|has been credited""", RegexOption.IGNORE_CASE)

/** Stands for the reference of a debit that runs by itself, such as an EMI or a fund. */
val AUTO_DEBITS = listOf("NACH", "ACH")

private val ENDING = Regex("""(?:\ba/?c\b|\bacct?\b|\baccount\b|\bcard\b)[ .:]*(?:no\b|number\b|ending\b|ending (?:with|in)\b|with\b|in\b|[ .:])*[x*.]*(\d{3,})""", RegexOption.IGNORE_CASE)
private val REF = Regex("""UPI/P2[AM]/(\d+)|\bref(?:erence)?\b[ .]*(?:no\b|number\b|id\b)?[ .:#]*(\w*\d{5,}\w*)""", RegexOption.IGNORE_CASE)

/** From the most to the least specific. Each ends where the payee's name ends. */
private val PAYEES = listOf(
    """UPI/P2[AM]/\d+/([^\n/]+)""",
    """\bACH-DR-([^-\n]+)""",
    """nach debit towards (.+?) for """,
    """transaction of .*? for (.+?) with ref""",
    """merchant: *(.+?)(?: sihub\b| trxn\b| date\b|[,\n]|$)""",
    """transfer(?:red)? to (?:(?:mr|mrs|ms)\.? )?(.+?)(?: a/?c\b| dt\b| on \d| ref\b|\. |\.?$|\n)""",
    """\bspent\b.*?\bat\s+(.+?)(?: on \d|\.? *\n|\. |\.$|$)""",
    """\bpaid at (.+?)(?: for | on \d|\. |$)""",
    """debited from a/?c.*?\bon (.+?) \d{1,2}[-/]""",
    """\b(?:paid|sent|debited|transferred|payment of)\b.*?\b(?:to|towards|at)\s+(?:vpa )?(.+?)(?: on \d| via | using | from | ref\b| (?:has |was |is )?(?:failed|declined|successful)|\. |\.$|\n|$)""",
).map { Regex(it, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) }

private val BANKS = listOf("AXIS" to "Axis", "SBI" to "SBI", "SBYONO" to "SBI", "HDFC" to "HDFC", "ICICI" to "ICICI", "KOTAK" to "Kotak", "PLUXEE" to "Pluxee",
    "SODEXO" to "Sodexo", "IDFC" to "IDFC", "INDUS" to "IndusInd", "YESB" to "Yes Bank", "PNB" to "PNB", "BOB" to "Bank of Baroda",
    "CANB" to "Canara", "UNION" to "Union Bank", "FEDB" to "Federal", "PAYTM" to "Paytm")

/** Indian senders look like AD-AXISBK-S. A phone number is a person, and a final P marks an advertisement. */
fun readSms(sender: String, text: String): Payment? {
    val parts = sender.uppercase().split("-")
    if (sender.none { it.isLetter() } || parts.size == 3 && parts[2] == "P") return null
    val code = if (parts.size > 1) parts[1] else parts[0]
    val bank = BANKS.firstOrNull { it.first in code }?.second ?: code
    val found = read(text, bank) ?: return null
    // A real bank message names the account or a reference; a toll tag has neither.
    if (text.contains("fastag", ignoreCase = true)) return found.copy(ending = "FASTag", card = false)
    return found.takeIf { it.ending.isNotEmpty() || it.ref.isNotEmpty() }
}

/** [app] stands for the account when the notification does not name one. */
fun readNotification(app: String, text: String): Payment? = read(text, app)?.let { if (it.ending.isEmpty()) it.copy(ending = app) else it }

private fun read(text: String, bank: String): Payment? {
    // Judged without the payee, whose name could contain any word.
    val payee = PAYEES.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }.orEmpty()
    val rest = if (payee.length < 3) text else text.replace(payee, " ")
    if (IGNORE.containsMatchIn(rest)) return null
    val spent = SPENT.find(text) ?: return null
    val paise = parsePaise(AMOUNT.find(spent.value)!!.groupValues[1]) ?: return null
    // Banks can report one automatic debit in two ways, neither with a reference.
    val ref = REF.find(text)?.let { it.groupValues[1] + it.groupValues[2] } ?: AUTO_DEBITS.firstOrNull { Regex("\\b$it\\b").containsMatchIn(text) }.orEmpty()
    return Payment(paise, payeeName(payee), ENDING.find(text)?.groupValues?.get(1)?.takeLast(4).orEmpty(), ref, bank,
        text.contains("credit card", ignoreCase = true))
}

/** Without stray spaces, dots and titles; names in capitals are easier to read as words. */
private fun payeeName(raw: String): String {
    val name = raw.replace(Regex("\\s+"), " ").trim(' ', '.', ',', '-', '*').replace(Regex("^(?:mr|mrs|ms|m/s)\\.? ", RegexOption.IGNORE_CASE), "").take(60)
    return if (name.none { it.isLowerCase() }) name.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else name
}

/** The same for every way of writing one name. */
fun payeeKey(name: String) = words(name).joinToString(" ")

/** Names of brokers, funds and savings schemes, and words an account for them may have in its name. */
private val INVESTING = listOf(
    "etmoney" to "etmoney et", "groww grow" to "groww grow", "zerodha kite coin" to "kite zerodha coin", "upstox" to "upstox", "indmoney" to "indmoney", "angel angelone" to "angel", "smallcase" to "smallcase",
    "dsp dspsm dspmf quant ppfas ppfamf sbimf axismf nippon nimf mirae kuvera mutual mf sip cams bsestarmf indianclearing" to "mutual mf sip fund funds",
    "nps protean npscra" to "nps", "ppf" to "ppf", "sukanya ssy" to "ssy sukanya",
).flatMap { (names, accounts) -> names.split(" ").map { it to accounts.split(" ") } }.toMap()

/** Null if the payee does not take investments, else words that the account for it may have. */
fun investing(payee: String): List<String>? = words(payee).let { w -> w.firstNotNullOfOrNull(INVESTING::get) ?: INVESTING[w.take(2).joinToString("")] }

/** Words in shop names, and the category icon they suggest. */
private val SHOPS = listOf(
    "Fuel" to "petroleum petrol fuel hpcl bpcl iocl indianoil oil",
    "Medicine" to "medical medico medicos medicals pharma pharmacy chemist chemists apollo netmeds pharmeasy",
    "Health" to "hospital clinic dental diagnostic diagnostics pathology lab",
    "Car" to "uber ola rapido fastag toll tollplaza parking",
    "Train" to "irctc metro railway railways uts",
    "Food" to "swiggy zomato restaurant hotel cafe dhaba biryani pizza dominos mcdonalds kfc canteen foods",
    "Sweets" to "sweets bakery bakers mithai icecream",
    "Dairy" to "dairy milk amul",
    "Fruit" to "fruit fruits", "Vegetables" to "vegetable vegetables sabzi bhaji",
    "Cart" to "dmart kirana grocery groceries supermarket bigbasket blinkit zepto instamart provision mart bazaar amazon flipkart",
    "Phone" to "airtel jio vodafone recharge", "Electricity" to "electricity msedcl mseb adani tatapower",
    "Gas" to "indane lpg gas", "Screen" to "netflix hotstar spotify youtube google anthropic openai",
    "Clothes" to "garments textiles myntra fashion cloth zudio", "Fun" to "bookmyshow cinema pvr inox",
).flatMap { (icon, words) -> words.split(" ").map { it to icon } }.toMap()

/** The kind of shop, as the key of a category icon, or null if the name does not tell. */
fun shopKind(payee: String): String? = words(payee).let { w -> w.firstNotNullOfOrNull(SHOPS::get) ?: w.firstOrNull()?.let { first ->
    // Cut or joined names such as AMAZONPAYINDIA.
    SHOPS.entries.firstOrNull { it.key.length >= 5 && first.startsWith(it.key) }?.value } ?: guessIcon(payee)?.key }
