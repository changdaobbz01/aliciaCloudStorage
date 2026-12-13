package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.ShareLinkSummaryResponse
import org.junit.Assert.*
import org.junit.Test

class ShareManagementPolicyTest {
    private fun share(id: Long, status: String, title: String = "共享资料$id") = ShareLinkSummaryResponse(
        id, "AbCd_$id", title, true, null, true, false, status, 3, null,
        "2026-12-13T18:30:21.123", "2026-12-13T18:30:21.123", 2,
    )
    private val links = listOf(share(1, "ACTIVE"), share(2, "EXPIRED"), share(3, "REVOKED"))
    @Test fun statusFiltersUseAuthoritativeServerState() {
        assertEquals(listOf(1L), visibleManagedShares(ShareManagementUiState(items = links, filter = ShareManagementFilter.ACTIVE), "https://example.test").map { it.id })
        assertEquals(listOf(2L, 3L), visibleManagedShares(ShareManagementUiState(items = links, filter = ShareManagementFilter.INVALID), "https://example.test").map { it.id })
    }
    @Test fun searchAcceptsUnicodeTitlesAndFullLinks() {
        assertEquals(listOf(2L), visibleManagedShares(ShareManagementUiState(items = links, submittedKeyword = "资料2"), "https://example.test").map { it.id })
        assertEquals(listOf(1L), visibleManagedShares(ShareManagementUiState(items = links, submittedKeyword = "HTTPS://EXAMPLE.TEST/share/abcd_1"), "https://example.test").map { it.id })
    }
    @Test fun searchAndStatusApplyTogetherWithoutChangingInput() {
        val state = ShareManagementUiState(items = links, filter = ShareManagementFilter.INVALID, submittedKeyword = "资料1")
        assertTrue(visibleManagedShares(state, "https://example.test").isEmpty())
        assertEquals(3, state.items.size)
    }
    @Test fun revokedOrUnknownLinksCannotBeRevokedAgain() {
        assertTrue(shareCanBeRevoked(links[0])); assertTrue(shareCanBeRevoked(links[1]))
        assertFalse(shareCanBeRevoked(links[2])); assertFalse(shareCanBeRevoked(share(4, "UNKNOWN")))
        assertEquals("已过期", shareManagementStatus(links[1])); assertEquals("已取消", shareManagementStatus(links[2]))
    }
    @Test fun copyUrlPreservesCodeCaseAndNormalizesTrailingSlash() {
        assertEquals("https://example.test/share/AbCd_1", shareManagementUrl("https://example.test/", "AbCd_1"))
    }
    @Test fun timestampsStayReadableWithoutSecondsOrCrash() {
        assertEquals("2026-12-13 18:30", formatShareManagementTime(links[0].createdAt))
        assertEquals("unknown", formatShareManagementTime("unknown"))
    }
}
