package com.vaultx.app

import com.vaultx.app.data.DateFilter
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class SearchEngineTest {

    @Test
    fun aliasResolutionMatchesIndianDocumentTerms() {
        assertTrue(SearchEngine.resolveAliasCategories("Aadhar").contains(DocumentCategories.AADHAAR))
        assertTrue(SearchEngine.resolveAliasCategories("aadhaar").contains(DocumentCategories.AADHAAR))
        assertTrue(SearchEngine.resolveAliasCategories("UIDAI").contains(DocumentCategories.AADHAAR))
        assertTrue(SearchEngine.resolveAliasCategories("DL").contains(DocumentCategories.DRIVING_LICENCE))
        assertTrue(SearchEngine.resolveAliasCategories("driving license").contains(DocumentCategories.DRIVING_LICENCE))
        assertTrue(SearchEngine.resolveAliasCategories("PAN Card").contains(DocumentCategories.PAN))
        assertTrue(SearchEngine.resolveAliasCategories("RC").contains(DocumentCategories.VEHICLE_RC))
        assertTrue(SearchEngine.resolveAliasCategories("car rc").contains(DocumentCategories.VEHICLE_RC))
        assertTrue(SearchEngine.resolveAliasCategories("epic").contains(DocumentCategories.VOTER_ID))
        assertTrue(SearchEngine.resolveAliasCategories("policy").contains(DocumentCategories.INSURANCE))
        assertTrue(SearchEngine.resolveAliasCategories("marksheet").contains(DocumentCategories.EDUCATION))
        assertTrue(SearchEngine.resolveAliasCategories("rupay").contains(DocumentCategories.BANK_CARDS))
    }

    @Test
    fun aliasResolutionHandlesBlankAndUnknownQueries() {
        assertTrue(SearchEngine.resolveAliasCategories("").isEmpty())
        assertTrue(SearchEngine.resolveAliasCategories("   ").isEmpty())
        assertTrue(SearchEngine.resolveAliasCategories("zzznomatch").isEmpty())
    }

    @Test
    fun dateFilterComputesExpectedCutoffs() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 23, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals(0L, DateFilter.ALL.minTimestampMs(now))
        assertEquals(now - TimeUnit.DAYS.toMillis(7), DateFilter.LAST_7_DAYS.minTimestampMs(now))
        assertEquals(now - TimeUnit.DAYS.toMillis(30), DateFilter.LAST_30_DAYS.minTimestampMs(now))

        val startOfYear = Calendar.getInstance().apply {
            timeInMillis = DateFilter.THIS_YEAR.minTimestampMs(now)
        }
        assertEquals(2026, startOfYear.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, startOfYear.get(Calendar.MONTH))
        assertEquals(1, startOfYear.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun recentSearchesDeduplicateIgnoreShortAndCapAtEight() {
        var list = emptyList<String>()
        list = SearchEngine.updateRecentSearches(list, " ")
        assertTrue(list.isEmpty())
        list = SearchEngine.updateRecentSearches(list, "a")
        assertTrue(list.isEmpty())

        list = SearchEngine.updateRecentSearches(list, "Aadhaar")
        list = SearchEngine.updateRecentSearches(list, "DL")
        list = SearchEngine.updateRecentSearches(list, "aadhaar")
        assertEquals(listOf("aadhaar", "DL"), list)

        repeat(10) { idx ->
            list = SearchEngine.updateRecentSearches(list, "Term $idx")
        }
        assertEquals(SearchEngine.MAX_RECENT_SEARCHES, list.size)
        assertEquals("Term 9", list.first())
    }

    @Test
    fun relativeTimeLabelsFormatAccurately() {
        val now = 10_000_000_000L
        assertEquals("", SearchEngine.relativeTimeLabel(0L, now))
        assertEquals("Just now", SearchEngine.relativeTimeLabel(now - 20_000L, now))
        assertEquals("15m ago", SearchEngine.relativeTimeLabel(now - TimeUnit.MINUTES.toMillis(15), now))
        assertEquals("3h ago", SearchEngine.relativeTimeLabel(now - TimeUnit.HOURS.toMillis(3), now))
        assertEquals("Yesterday", SearchEngine.relativeTimeLabel(now - TimeUnit.DAYS.toMillis(1), now))
        assertEquals("5d ago", SearchEngine.relativeTimeLabel(now - TimeUnit.DAYS.toMillis(5), now))
        assertEquals("2mo ago", SearchEngine.relativeTimeLabel(now - TimeUnit.DAYS.toMillis(65), now))
    }
}
