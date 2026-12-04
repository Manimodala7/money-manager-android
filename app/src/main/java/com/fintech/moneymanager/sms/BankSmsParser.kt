package com.fintech.moneymanager.sms

data class ParsedSmsTransaction(
    val amount: Double,
    val type: String, // "EXPENSE" or "INCOME"
    val bankName: String, // Maps strictly to your 5 registered accounts
    val merchant: String,
    val paymentMode: String
)

object BankSmsParser {

    private val amountRegex = Regex(
        pattern = """(?:Rs\.?:?|INR|₹)\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        option = RegexOption.IGNORE_CASE
    )

    private val debitRegex = Regex(
        pattern = """\b(debited|dr\.?|spent|sent|paid|withdrawn|purchase)\b""",
        option = RegexOption.IGNORE_CASE
    )
    private val creditRegex = Regex(
        pattern = """\b(credited|cr\.?|received|deposited|refund|reversed)\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val merchantRegex = Regex(
        pattern = """(?:at|to|from|towards|vpa|fv\.)\s*([A-Za-z0-9@._\-\s]{2,28}?)(?:\s+on|\s+ref|\s+upi|\s+bal|\.|,|$)""",
        option = RegexOption.IGNORE_CASE
    )

    private val spamKeywords = listOf(
        "otp", "one time password", "wallet cash", "cashback*", "flat ",
        "off +", "% off", "voucher", "coupon", "promo code", "offer",
        "seafood", "meats", "rummy", "fantasy", "loan approved",
        "pre-approved", "apply now", "enjoy additional", "enjoy additonal",
        "free delivery", "win rs"
    )

    fun parse(sender: String, body: String): ParsedSmsTransaction? {
        val lowerBody = body.lowercase()

        if (spamKeywords.any { lowerBody.contains(it) }) {
            return null
        }

        val accountName = detectUserAccount(sender, body) ?: return null

        val debitMatch = debitRegex.find(body)
        val creditMatch = creditRegex.find(body)
        if (debitMatch == null && creditMatch == null) return null

        val type = when {
            debitMatch != null && creditMatch == null -> "EXPENSE"
            creditMatch != null && debitMatch == null -> "INCOME"
            debitMatch != null && creditMatch != null -> {
                if (creditMatch.range.first < debitMatch.range.first) "INCOME" else "EXPENSE"
            }
            else -> return null
        }

        val amountMatch = amountRegex.find(body) ?: return null
        val rawAmount = amountMatch.groupValues[1].replace(",", "")
        val amount = rawAmount.toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null

        val paymentMode = when {
            accountName == "Credit Card xx1009" ||
                accountName == "ICICI Credit Card xx3008" ||
                lowerBody.contains("credit card") -> "Credit Card"
            lowerBody.contains("upi") || lowerBody.contains("vpa") -> "UPI"
            else -> "Bank Transfer"
        }

        val merchantMatch = merchantRegex.find(body)
        val extractedMerchant = merchantMatch?.groupValues?.get(1)?.trim()
        val merchant = if (
            !extractedMerchant.isNullOrEmpty() &&
            !extractedMerchant.contains("your credit card", true) &&
            !extractedMerchant.contains("your account", true)
        ) {
            extractedMerchant
        } else {
            "$accountName ${if (type == "EXPENSE") "Debit" else "Credit"}"
        }

        return ParsedSmsTransaction(
            amount = amount,
            type = type,
            bankName = accountName,
            merchant = merchant,
            paymentMode = paymentMode
        )
    }

    private fun detectUserAccount(sender: String, body: String): String? {
        val combined = "$sender $body".lowercase()
        val hasAccountRef = Regex("""\b(a/c|acct|account|card|sb a/c|xx|\*\d{3,4})\b""").containsMatchIn(combined)

        return when {
            Regex("""(?:xx|\*|ending\s+with|card\s*)\s*3008\b""").containsMatchIn(combined) ||
                (combined.contains("icici") && combined.contains("3008")) || combined.contains("3008") -> "ICICI Credit Card xx3008"

            Regex("""(?:xx|\*|ending\s+with|card\s*)\s*1009\b""").containsMatchIn(combined) ||
                combined.contains("1009") -> "Credit Card xx1009"

            Regex("""(?:a/c|acct|account|xx|\*)\s*\*?\s*0007\b""").containsMatchIn(combined) ||
                (combined.contains("union") && hasAccountRef) || combined.contains("0007") -> "Union Bank *0007"

            Regex("""(?:xx|a/c|acct|account|\*)\s*\*?\s*002\b""").containsMatchIn(combined) ||
                (combined.contains("icici") && !combined.contains("credit card") && hasAccountRef) || combined.contains("002") -> "ICICI Bank XX002"

            Regex("""(?:xx|a/c|acct|account|\*)\s*\*?\s*9448\b""").containsMatchIn(combined) ||
                (combined.contains("slice") && hasAccountRef) || combined.contains("9448") -> "Slice xx9448"

            else -> null
        }
    }
}
