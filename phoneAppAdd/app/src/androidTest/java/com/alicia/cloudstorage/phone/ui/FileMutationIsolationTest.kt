package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FileMutationIsolationTest : AsyncIsolationFixture() {
    private fun filesReady() {
        main { model.openFolderFromAssistant(target.id, target.name) }
        await { model.uiState.value.files.currentFolderId == target.id && model.uiState.value.files.items.any { it.id == textA.id } }
        ready()
    }
    private fun selectFile(id: Long) = main { model.clearNodeSelection(false); model.toggleNodeSelection(false, id) }
    private fun selectTrash(id: Long) = main { model.clearNodeSelection(true); model.toggleNodeSelection(true, id) }
    private suspend fun seedTrash() {
        repo.moveNodeToTrash(base, receiver, textA.id)
        repo.moveNodeToTrash(base, receiver, textB.id)
        main { model.selectTab(AppTab.TRASH); model.refreshCurrentTab() }
        await { model.uiState.value.trash.items.any { it.id == textA.id } && model.uiState.value.trash.items.any { it.id == textB.id } }
        ready()
    }
    private suspend fun trash(token: String = receiver) = repo.fetchTrashNodes(base, token, "", StorageNodeFilter.ALL).items

    @Test fun oldCreateCannotFinishNewAccountOperation() {
        val old = gate("create-old", "/api/storage/folders", method = "POST")
        var oldCallback = 0
        main { model.createFolder("Old-$prefix") { oldCallback++ } }; seen(old)
        changeAccount()
        val current = gate("create-current", "/api/storage/folders", actor = 89, method = "POST")
        main { model.createFolder("Current-$prefix") }; seen(current)
        release(old)
        assertTrue(model.uiState.value.files.isCreatingFolder)
        assertEquals(0, oldCallback)
        release(current)
        await { !model.uiState.value.files.isCreatingFolder }
        assertEquals(89L, model.uiState.value.currentUser?.id)
    }
    @Test fun oldCreateUnauthorizedCannotExpireNewAccount() {
        val old = gate("create-auth", "/api/storage/folders", 401, method = "POST")
        main { model.createFolder("Old-$prefix") }; seen(old)
        changeAccount()
        val current = gate("create-wait", "/api/storage/folders", actor = 89, method = "POST")
        main { model.createFolder("Current-$prefix") }; seen(current)
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertTrue(model.uiState.value.files.isCreatingFolder)
        release(current)
    }
    @Test fun createKeepsOriginalParentAndCannotCloseAnotherDirectory() = runBlocking {
        filesReady()
        val next = repo.createFolder(base, receiver, null, "Next-$prefix")
        val old = gate("create-parent", "/api/storage/folders", method = "POST")
        var oldCallback = 0
        main { model.createFolder("Created-$prefix") { oldCallback++ } }; seen(old)
        main { model.openFolderFromAssistant(next.id, next.name) }
        await { model.uiState.value.files.currentFolderId == next.id }
        release(old)
        assertEquals(next.id, model.uiState.value.files.currentFolderId)
        assertFalse(model.uiState.value.files.isCreatingFolder)
        assertEquals(0, oldCallback)
        assertTrue(nodes(receiver, target.id).any { it.name == "Created-$prefix" })
        assertTrue(nodes(receiver, next.id).none { it.name == "Created-$prefix" })
    }
    @Test fun roundTripToSameDirectoryKeepsNewCreationBusy() = runBlocking {
        filesReady()
        val next = repo.createFolder(base, receiver, null, "Next-$prefix")
        val old = gate("create-round-trip", "/api/storage/folders", method = "POST")
        var oldCallback = 0
        main { model.createFolder("Old-$prefix") { oldCallback++ } }; seen(old)
        main { model.openFolderFromAssistant(next.id, next.name); model.openFolderFromAssistant(target.id, target.name) }
        val current = gate("create-same-folder", "/api/storage/folders", method = "POST")
        main { model.createFolder("Current-$prefix") }; seen(current)
        release(old)
        assertTrue(model.uiState.value.files.isCreatingFolder)
        assertEquals(0, oldCallback)
        release(current)
        await { !model.uiState.value.files.isCreatingFolder }
    }
    @Test fun duplicateCreateSubmitsOnce() {
        val start = lab("status").getJSONArray("records").length()
        val pending = gate("create-once", "/api/storage/folders", method = "POST")
        main { model.createFolder("Once-$prefix"); model.createFolder("Once-$prefix") }; seen(pending)
        Thread.sleep(250)
        val records = lab("status").getJSONArray("records")
        val count = (start until records.length()).map { records.getJSONObject(it) }.count {
            it.getString("path") == "/api/storage/folders" && it.getString("method") == "POST"
        }
        assertEquals(1, count)
        release(pending)
    }
    @Test fun oldBatchMoveCannotClearNewSelectionOrBusyState() = runBlocking {
        filesReady(); selectFile(textA.id)
        val destination = repo.createFolder(base, receiver, null, "Destination-$prefix")
        val old = gate("move-old", "/api/storage/nodes/batch/move", method = "PUT")
        var oldCallback = 0
        var newCallback = 0
        main { model.moveSelectedNodes(null) { oldCallback++ } }; seen(old)
        selectFile(textB.id)
        val current = gate("move-new", "/api/storage/nodes/batch/move", method = "PUT")
        main { model.moveSelectedNodes(destination.id) { newCallback++ } }; seen(current)
        release(old)
        assertTrue(model.uiState.value.files.isBatchActing)
        assertEquals(setOf(textB.id), model.uiState.value.files.selectedNodeIds)
        assertEquals(0, oldCallback)
        release(current)
        await { !model.uiState.value.files.isBatchActing }
        assertEquals(1, newCallback)
        assertTrue(nodes(receiver).any { it.id == textA.id })
        assertTrue(nodes(receiver, destination.id).any { it.id == textB.id })
    }
    @Test fun oldBatchTrashFailureCannotStopNewTrash() = runBlocking {
        filesReady(); selectFile(textA.id)
        val old = gate("trash-old-error", "/api/storage/nodes/batch/trash", 503, method = "POST")
        main { model.moveSelectedNodesToTrash() }; seen(old)
        selectFile(textB.id)
        val current = gate("trash-new", "/api/storage/nodes/batch/trash", method = "POST")
        main { model.moveSelectedNodesToTrash() }; seen(current)
        val notices = messages.toList()
        release(old)
        assertTrue(model.uiState.value.files.isBatchActing)
        assertEquals(setOf(textB.id), model.uiState.value.files.selectedNodeIds)
        assertEquals(notices, messages.toList())
        release(current)
        await { !model.uiState.value.files.isBatchActing }
        assertTrue(nodes(receiver, target.id).any { it.id == textA.id })
        assertTrue(trash().any { it.id == textB.id })
    }
    @Test fun oldBatchRestoreCannotStopNewRestore() = runBlocking {
        seedTrash(); selectTrash(textA.id)
        val old = gate("restore-old", "/api/storage/trash/batch/restore", method = "POST")
        main { model.restoreSelectedNodes() }; seen(old)
        selectTrash(textB.id)
        val current = gate("restore-new", "/api/storage/trash/batch/restore", method = "POST")
        main { model.restoreSelectedNodes() }; seen(current)
        release(old)
        assertTrue(model.uiState.value.trash.isBatchActing)
        assertEquals(setOf(textB.id), model.uiState.value.trash.selectedNodeIds)
        release(current)
        await { !model.uiState.value.trash.isBatchActing }
        assertTrue(nodes(receiver, target.id).map { it.id }.containsAll(listOf(textA.id, textB.id)))
    }
    @Test fun oldBatchDeleteUnauthorizedCannotExpireNewAccount() = runBlocking {
        seedTrash(); selectTrash(textA.id)
        val old = gate("delete-old-auth", "/api/storage/trash/batch/delete", 401, method = "POST")
        main { model.permanentlyDeleteSelectedNodes() }; seen(old)
        repo.moveNodeToTrash(base, other, otherTarget.id)
        changeAccount()
        main { model.selectTab(AppTab.TRASH); model.refreshCurrentTab() }
        await { model.uiState.value.trash.items.any { it.id == otherTarget.id } }
        selectTrash(otherTarget.id)
        val current = gate("delete-new-account", "/api/storage/trash/batch/delete", actor = 89, method = "POST")
        main { model.permanentlyDeleteSelectedNodes() }; seen(current)
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertTrue(model.uiState.value.trash.isBatchActing)
        release(current)
        await { !model.uiState.value.trash.isBatchActing }
        assertTrue(trash(receiver).any { it.id == textA.id })
        assertTrue(trash(other).none { it.id == otherTarget.id })
    }
    @Test fun oldSingleTrashCannotClearNewRow() = runBlocking {
        filesReady()
        val old = gate("single-trash-old", "/api/storage/nodes/${textA.id}", method = "DELETE")
        main { model.moveNodeToTrash(textA) }; seen(old)
        val current = gate("single-trash-new", "/api/storage/nodes/${textB.id}", method = "DELETE")
        main { model.moveNodeToTrash(textB) }; seen(current)
        release(old)
        assertEquals(textB.id, model.uiState.value.files.actionNodeId)
        release(current)
        await { model.uiState.value.files.actionNodeId == null }
        assertTrue(trash().map { it.id }.containsAll(listOf(textA.id, textB.id)))
    }
    @Test fun oldSingleRestoreCannotClearNewRow() = runBlocking {
        seedTrash()
        val old = gate("single-restore-old", "/api/storage/trash/${textA.id}/restore", method = "POST")
        main { model.restoreNode(textA) }; seen(old)
        val current = gate("single-restore-new", "/api/storage/trash/${textB.id}/restore", method = "POST")
        main { model.restoreNode(textB) }; seen(current)
        release(old)
        assertEquals(textB.id, model.uiState.value.trash.actionNodeId)
        release(current)
        await { model.uiState.value.trash.actionNodeId == null }
        assertTrue(nodes(receiver, target.id).map { it.id }.containsAll(listOf(textA.id, textB.id)))
    }
    @Test fun oldSingleDeleteCannotClearNewRow() = runBlocking {
        seedTrash()
        val old = gate("single-delete-old", "/api/storage/trash/${textA.id}", method = "DELETE")
        main { model.permanentlyDeleteNode(textA) }; seen(old)
        val current = gate("single-delete-new", "/api/storage/trash/${textB.id}", method = "DELETE")
        main { model.permanentlyDeleteNode(textB) }; seen(current)
        release(old)
        assertEquals(textB.id, model.uiState.value.trash.actionNodeId)
        release(current)
        await { model.uiState.value.trash.actionNodeId == null }
        assertTrue(trash().none { it.id == textA.id || it.id == textB.id })
    }
    @Test fun currentMoveFailureRetainsSelectionAndCanRetry() = runBlocking {
        filesReady(); selectFile(textA.id)
        val failed = gate("move-retry", "/api/storage/nodes/batch/move", 503, method = "PUT")
        main { model.moveSelectedNodes(null) }; seen(failed); release(failed)
        await { !model.uiState.value.files.isBatchActing }
        assertEquals(setOf(textA.id), model.uiState.value.files.selectedNodeIds)
        main { model.moveSelectedNodes(null) }
        await { !model.uiState.value.files.isBatchActing && model.uiState.value.files.selectedNodeIds.isEmpty() }
        assertTrue(nodes(receiver).any { it.id == textA.id })
    }
    @Test fun directoryChangeClearsRenameBusyAndProtectsNewRename() = runBlocking {
        filesReady(); selectFile(textA.id)
        main { model.beginSelectedNodeRename() }
        val old = gate("rename-navigation", "/api/storage/nodes/${textA.id}/rename", method = "PUT")
        main { model.renameSelectedNode("Old-$prefix.txt") }; seen(old)
        val next = repo.createFolder(base, receiver, null, "Next-$prefix")
        main { model.openFolderFromAssistant(next.id, next.name) }
        assertNull(model.uiState.value.files.renameTarget)
        assertFalse(model.uiState.value.files.renameSubmitting)
        filesReady(); selectFile(textB.id)
        main { model.beginSelectedNodeRename() }
        val current = gate("rename-new-navigation", "/api/storage/nodes/${textB.id}/rename", method = "PUT")
        main { model.renameSelectedNode("Current-$prefix.txt") }; seen(current)
        release(old)
        assertEquals(textB.id, model.uiState.value.files.renameTarget?.id)
        assertTrue(model.uiState.value.files.renameSubmitting)
        release(current)
        await { model.uiState.value.files.renameTarget == null }
    }
}
