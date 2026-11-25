package moneyman.domain.automation

import moneyman.domain.EntryType

data class Merchant(val label: String, val key: String)

data class CategorySuggestion(val category: String, val explanation: String)
data class AccountEvidence(val source: String, val account: String, val maskedSuffix: String = "")

private val merchantAliases = listOf(
    Regex("^WALMART(?: #?[0-9]+)?$", RegexOption.IGNORE_CASE) to "Walmart",
    Regex("^UBER \\*TRIP$", RegexOption.IGNORE_CASE) to "Uber",
    Regex("^AMZN MKTP US$", RegexOption.IGNORE_CASE) to "Amazon",
    Regex("^STARBUCKS STORE [0-9]+$", RegexOption.IGNORE_CASE) to "Starbucks",
)

fun normalizeMerchant(raw: String): Merchant {
    val clean = raw.trim().replace(Regex("\\s+"), " ")
    val label = merchantAliases.firstOrNull { it.first.matches(clean) }?.second ?: clean
    return Merchant(label, label.lowercase())
}

fun suggestCategory(
    merchant: Merchant,
    type: EntryType,
    explicit: String?,
    previousCategories: List<String>,
    categoriesByName: Map<String, String>,
): CategorySuggestion? {
    explicit?.let { return CategorySuggestion(it, "Your merchant rule") }
    if (previousCategories.size >= 2 && previousCategories.distinct().size == 1) {
        return CategorySuggestion(previousCategories.first(), "Consistent approved transactions")
    }
    if (type != EntryType.EXPENSE) return null
    val category = when (merchant.key) {
        "walmart" -> "groceries"
        "uber" -> "transport"
        "starbucks" -> "food & dining"
        else -> null
    }
    if (category != null) {
        categoriesByName[category]?.let { return CategorySuggestion(it, "Merchant suggestion") }
    }
    val words = merchant.key.split(Regex("[^a-z0-9]+"))
    val keyword = when {
        words.any { it in listOf("grocery", "groceries", "supermarket") } -> "groceries"
        words.any { it in listOf("cafe", "restaurant", "bakery") } -> "food & dining"
        else -> return null
    }
    return categoriesByName[keyword]?.let { CategorySuggestion(it, "Merchant name contains a category keyword") }
}

fun suggestAccount(source: String, maskedSuffix: String?, mappings: List<AccountEvidence>, previous: List<String>): String? {
    val sourceMatches = mappings.filter { it.source == source }
    val eligible = if (maskedSuffix == null) emptyList() else sourceMatches.filter { it.maskedSuffix == maskedSuffix }
    if (eligible.isNotEmpty()) return eligible.map { it.account }.distinct().singleOrNull()
    val general = sourceMatches.filter { it.maskedSuffix.isEmpty() }
    if (general.isNotEmpty()) return general.map { it.account }.distinct().singleOrNull()
    return previous.distinct().singleOrNull()
}
