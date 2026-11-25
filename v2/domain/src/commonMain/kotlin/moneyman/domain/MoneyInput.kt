package moneyman.domain

/** Converts a decimal amount using the precision supplied by the ledger currency. */
fun parseMinorUnits(input: String, fractionDigits: Int): Long {
    require(fractionDigits in 0..4)
    val value = input.trim()
    val negative = value.startsWith('-')
    val parts = value.removePrefix("-").split('.')
    val whole = parts.first()
    val fraction = parts.getOrElse(1) { "" }
    require(parts.size <= 2 && whole.isNotEmpty() && whole.all { it in '0'..'9' })
    require(parts.size == 1 || fraction.isNotEmpty())
    require(fraction.length <= fractionDigits && fraction.all { it in '0'..'9' })
    val digits = whole + fraction.padEnd(fractionDigits, '0')
    return ((if (negative) "-" else "") + digits).toLongOrNull()
        ?: throw ArithmeticException("Amount exceeds the supported range")
}
