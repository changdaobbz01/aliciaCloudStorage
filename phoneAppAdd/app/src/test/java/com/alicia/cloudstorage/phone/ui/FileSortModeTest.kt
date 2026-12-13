package com.alicia.cloudstorage.phone.ui

import org.junit.Assert.*
import org.junit.Test

class FileSortModeTest {
    @Test fun comprehensiveSortUsesTheExistingEndpointDefaults() {
        assertEquals(StorageQuerySort("name", "asc"), FileSortMode.ORIGINAL.serverSort())
        assertEquals(StorageQuerySort("deletedAt", "desc"), FileSortMode.ORIGINAL.serverSort(trashMode = true))
    }

    @Test fun explicitModesUseTheSameServerContractForFilesAndTrash() {
        val expected = listOf("name:asc", "name:desc", "updatedAt:desc", "updatedAt:asc", "size:desc", "size:asc")
        for (trash in listOf(false, true)) {
            assertEquals(expected, FileSortMode.entries.drop(1).map { it.serverSort(trash).let { s -> "${s.field}:${s.direction}" } })
        }
    }
}
