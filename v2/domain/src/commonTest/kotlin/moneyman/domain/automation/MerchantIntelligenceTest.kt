package moneyman.domain.automation

import moneyman.domain.EntryType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MerchantIntelligenceTest {
    @Test
    fun knownAliasesCollapseWhileUnknownMerchantsKeepTheirDisplayText() {
        assertEquals(Merchant("Walmart", "walmart"), normalizeMerchant("  wALMART   #123  "))
        assertEquals(Merchant("Uber", "uber"), normalizeMerchant("UBER *TRIP"))
        assertEquals(Merchant("Café 57", "café 57"), normalizeMerchant(" Café   57 "))
        assertEquals(Merchant("Walmart Pharmacy", "walmart pharmacy"), normalizeMerchant("Walmart Pharmacy"))
    }

    @Test
    fun explicitRuleOutranksHistoryAndMerchantHeuristic() {
        val merchant = normalizeMerchant("WALMART #318")
        val known = mapOf("groceries" to "groceries-id")
        assertEquals("preferred", suggestCategory(merchant, EntryType.EXPENSE, "preferred",
            listOf("earlier", "earlier"), known)?.category)
        assertEquals("earlier", suggestCategory(merchant, EntryType.EXPENSE, null,
            listOf("earlier", "earlier"), known)?.category)
        assertEquals("groceries-id", suggestCategory(merchant, EntryType.EXPENSE, null,
            listOf("earlier", "different"), known)?.category)
        assertNull(suggestCategory(merchant, EntryType.INCOME, null, emptyList(), known))
        assertNull(suggestCategory(normalizeMerchant("Cafeteria"), EntryType.EXPENSE, null, emptyList(),
            mapOf("food & dining" to "dining")))
    }

    @Test
    fun exactSourceAndSuffixOutrankFallbacksButAmbiguousMatchesAbstain() {
        val general = AccountEvidence("bank", "default")
        val exact = AccountEvidence("bank", "cash", "0042")
        val otherSource = AccountEvidence("other-bank", "foreign", "0042")
        val evidence = listOf(general, exact, otherSource)
        assertEquals("cash", suggestAccount("bank", "0042", evidence, listOf("historical")))
        assertEquals("default", suggestAccount("bank", "0099", evidence, listOf("historical")))
        assertNull(suggestAccount("bank", "0042", evidence + exact.copy(account = "card"), listOf("historical")))
        assertNull(suggestAccount("bank", null, evidence + general.copy(account = "card"), listOf("historical")))
        assertNull(suggestAccount("unknown", "0042", evidence, listOf("cash", "card")))
    }
}
