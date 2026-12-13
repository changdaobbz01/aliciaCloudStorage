package com.alicia.cloudstorage.phone.ui

internal enum class FileMutationScope(val trash: Boolean, val batch: Boolean = false) {
    CREATE(false), FILES_BATCH(false, true), TRASH_BATCH(true, true), FILES_ITEM(false), TRASH_ITEM(true),
}

internal class FileMutationContext(
    val scope: FileMutationScope,
    val session: AuthSession,
    val query: Any,
    val viewGeneration: Long,
    val selectionGeneration: Long,
    val nodeId: Long?,
    val pickerGeneration: Long,
    val pickerScoped: Boolean,
)
