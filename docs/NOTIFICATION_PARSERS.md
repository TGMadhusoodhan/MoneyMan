# Notification parsers

The parser registry provides five **synthetic** profiles. Fixture identifiers cannot be Android package names. No production financial application has been verified against authorized notification samples, and the registry accepts no live package identifiers.

| Fixture source | Accepted examples | Ledger proposal |
|---|---|---|
| `fixture:chase` | `Completed card purchase: USD 25.00 at WALMART #1234` | Expense |
| `fixture:wallet` | `Payment completed: $25.00 to Walmart` | USD expense |
| `fixture:google-wallet` | `Google Wallet fixture · Purchase settled: USD 25.00 at Merchant`, `Google Wallet fixture · Refund settled: USD 25.00 from Merchant` | Settled purchase as expense or settled refund as income |
| `fixture:samsung-wallet` | `Samsung Wallet fixture · Card purchase posted: USD 25.00 at Merchant`, `Samsung Wallet fixture · Card refund posted: USD 25.00 from Merchant` | Posted purchase as expense or posted refund as income |
| `fixture:generic` | `Purchase completed: INR 25.00 at Merchant`, `Refund received: EUR 25.00 from Merchant`, `Payment received: GBP 25.00 from Merchant`, `Fee posted: USD 25.00 by Merchant` | Purchase or fee as expense, refund or received payment as income |
| `fixture:generic` | `Purchase completed (decimal comma): EUR 1.025,50 at Merchant` | Expense |

The registry first checks the caller's allowlist and then resolves the exact source identifier. The parser matches an entire transaction template. Pending authorizations, failures, declines, reversals, OTPs and security messages cannot become candidates. Unknown or incomplete formats need manual review. Internal and account transfers and card repayments require manual transfer entry so both accounts are selected. They cannot become expense or income candidates.

Amounts are positive integer minor units. Dot-decimal and explicitly labeled comma-decimal templates validate grouping and precision before conversion. The synthetic parser recognizes USD, EUR, GBP, INR, CAD, AUD, JPY, KRW and KWD. Ambiguous symbols require a currency-bearing profile. The wallet fixture explicitly defines its dollar symbol as USD. The ledger currency must match the extracted currency before the parser returns a candidate.

The event supplies the notification posting timestamp in milliseconds. The parser does not infer settlement time. Optional suffixes use ` | card ending 1234` and ` | ref ABC123`. The merchant and reference are bounded, and long numeric sequences are rejected. Raw text is used only as parser input and redacted from the input object's string representation.

## Live source roadmap

The following sources remain unverified. Names identify roadmap targets and are not package identifiers or compatibility claims.

| Region or platform | Planned sources |
|---|---|
| United States | Chase, Capital One, Bank of America, Wells Fargo, Citi, Discover, American Express, PayPal, Venmo, Cash App |
| India | Google Pay, PhonePe, Paytm, HDFC Bank, ICICI Bank, State Bank of India, Axis Bank |
| Wallets | Google Wallet, Samsung Wallet |

Google identifies its Wallet package as `com.google.android.apps.walletnfcrel` in its store listing. Samsung links to `com.samsung.android.spay` in its official documentation. Both package IDs are excluded from the fixture parser registry. [Google Wallet on Google Play](https://play.google.com/store/apps/details?id=com.google.android.apps.walletnfcrel) · [Samsung Wallet Galaxy Store listing referenced by Samsung](https://galaxystore.samsung.com/detail/com.samsung.android.spay) · [Samsung document](https://images.samsung.com/is/content/samsung/assets/pt/docs/REGULAMENTO_Mini_Maratona.pdf)

Validation requires authorized sanitized examples, source package provenance, and negative fixtures for non-transaction content. Pending, transfer, withdrawal, and localized notification formats remain unsupported until their meaning can be validated. Live collection requires the storage and migration verification described in the security documentation.
