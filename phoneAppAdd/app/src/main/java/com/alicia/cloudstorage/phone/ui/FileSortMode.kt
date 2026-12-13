package com.alicia.cloudstorage.phone.ui

internal enum class FileSortCriterion(val label: String) {
    ORIGINAL("综合"),
    NAME("名称"),
    UPDATED_AT("日期"),
    SIZE("大小"),
}

enum class FileSortMode(
    val toolbarLabel: String,
    internal val criterion: FileSortCriterion,
    val descending: Boolean,
) {
    ORIGINAL("综合排序", FileSortCriterion.ORIGINAL, false),
    NAME_ASC("名称升序", FileSortCriterion.NAME, false),
    NAME_DESC("名称降序", FileSortCriterion.NAME, true),
    UPDATED_DESC("日期降序", FileSortCriterion.UPDATED_AT, true),
    UPDATED_ASC("日期升序", FileSortCriterion.UPDATED_AT, false),
    SIZE_DESC("大小降序", FileSortCriterion.SIZE, true),
    SIZE_ASC("大小升序", FileSortCriterion.SIZE, false),
}

internal fun defaultFileSortMode(criterion: FileSortCriterion): FileSortMode =
    when (criterion) {
        FileSortCriterion.ORIGINAL -> FileSortMode.ORIGINAL
        FileSortCriterion.NAME -> FileSortMode.NAME_ASC
        FileSortCriterion.UPDATED_AT -> FileSortMode.UPDATED_DESC
        FileSortCriterion.SIZE -> FileSortMode.SIZE_DESC
    }

internal fun fileSortDirectionOptions(criterion: FileSortCriterion): List<Pair<FileSortMode, String>> =
    when (criterion) {
        FileSortCriterion.ORIGINAL -> emptyList()
        FileSortCriterion.NAME -> listOf(
            FileSortMode.NAME_ASC to "A-Z / 中文升序",
            FileSortMode.NAME_DESC to "Z-A / 中文降序",
        )
        FileSortCriterion.UPDATED_AT -> listOf(
            FileSortMode.UPDATED_DESC to "最新在前",
            FileSortMode.UPDATED_ASC to "最早在前",
        )
        FileSortCriterion.SIZE -> listOf(
            FileSortMode.SIZE_DESC to "大文件在前",
            FileSortMode.SIZE_ASC to "小文件在前",
        )
    }

internal data class StorageQuerySort(val field: String, val direction: String)

internal fun FileSortMode.serverSort(trashMode: Boolean = false): StorageQuerySort = when (this) {
    FileSortMode.ORIGINAL -> if (trashMode) StorageQuerySort("deletedAt", "desc") else StorageQuerySort("name", "asc")
    FileSortMode.NAME_ASC -> StorageQuerySort("name", "asc")
    FileSortMode.NAME_DESC -> StorageQuerySort("name", "desc")
    FileSortMode.UPDATED_ASC -> StorageQuerySort("updatedAt", "asc")
    FileSortMode.UPDATED_DESC -> StorageQuerySort("updatedAt", "desc")
    FileSortMode.SIZE_ASC -> StorageQuerySort("size", "asc")
    FileSortMode.SIZE_DESC -> StorageQuerySort("size", "desc")
}
