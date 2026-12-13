package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.ShareLinkSummaryResponse
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class ShareManagementFilter(val label: String) { ALL("全部"), ACTIVE("分享中"), INVALID("已失效") }

data class ShareManagementUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val items: List<ShareLinkSummaryResponse> = emptyList(),
    val error: String? = null,
    val filter: ShareManagementFilter = ShareManagementFilter.ALL,
    val keyword: String = "",
    val submittedKeyword: String = "",
    val pendingRevokeId: Long? = null,
    val revokingId: Long? = null,
)

internal fun shareManagementUrl(baseUrl: String, code: String): String = "${baseUrl.trimEnd('/')}/share/$code"

internal fun shareManagementStatus(share: ShareLinkSummaryResponse): String = when (share.status) {
    "ACTIVE" -> "分享中"
    "EXPIRED" -> "已过期"
    "REVOKED" -> "已取消"
    else -> "不可用"
}

internal fun shareCanBeRevoked(share: ShareLinkSummaryResponse): Boolean = share.status in setOf("ACTIVE", "EXPIRED")

internal fun visibleManagedShares(state: ShareManagementUiState, baseUrl: String): List<ShareLinkSummaryResponse> {
    val keyword = state.submittedKeyword.trim()
    return state.items.filter { share ->
        val matchesStatus = when (state.filter) {
            ShareManagementFilter.ALL -> true
            ShareManagementFilter.ACTIVE -> share.status == "ACTIVE"
            ShareManagementFilter.INVALID -> share.status != "ACTIVE"
        }
        matchesStatus && (keyword.isBlank() || share.title.contains(keyword, true) ||
            shareManagementUrl(baseUrl, share.shareCode).contains(keyword, true))
    }
}

internal fun formatShareManagementTime(value: String): String = runCatching {
    LocalDateTime.parse(value).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}.getOrElse { value.replace('T', ' ').take(16) }
