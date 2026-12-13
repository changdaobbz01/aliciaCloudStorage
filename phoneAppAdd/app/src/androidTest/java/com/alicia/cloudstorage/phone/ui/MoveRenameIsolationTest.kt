package com.alicia.cloudstorage.phone.ui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MoveRenameIsolationTest : AsyncIsolationFixture() {
    private fun filesReady() {
        main { model.openFolderFromAssistant(target.id, target.name) }
        await { model.uiState.value.files.items.any { it.id == textA.id } }
    }
    private fun renameA() {
        filesReady()
        main { model.clearNodeSelection(false); model.toggleNodeSelection(false, textA.id); model.beginSelectedNodeRename() }
    }
    @Test fun newMoveTargetRequestRejectsOldSnapshot() = runBlocking {
        val old = gate("move-snapshot", "/api/storage/folders")
        main { model.loadMoveTargets() }; seen(old)
        val latest = repo.createFolder(base, receiver, null, "Latest-$prefix")
        main { model.loadMoveTargets() }
        await { !model.uiState.value.files.moveTargetLoading && model.uiState.value.files.moveTargetFolders.any { it.id == latest.id } }
        release(old)
        assertTrue(model.uiState.value.files.moveTargetFolders.any { it.id == latest.id })
    }
    @Test fun closingMoveTargetsDoesNotRepopulateHiddenFolders() {
        val old = gate("move-close", "/api/storage/folders")
        main { model.loadMoveTargets() }; seen(old)
        main { model.closeMoveTargets() }
        val before = model.uiState.value.files.moveTargetFolders
        release(old)
        assertFalse(model.uiState.value.files.moveTargetLoading)
        assertEquals(before, model.uiState.value.files.moveTargetFolders)
    }
    @Test fun oldMoveUnauthorizedCannotExpireAccountOrFinishNewLoading() {
        val old = gate("move-auth", "/api/storage/folders", 401)
        main { model.loadMoveTargets() }; seen(old)
        changeAccount()
        val current = gate("move-new-account", "/api/storage/folders", actor = 89)
        main { model.loadMoveTargets() }; seen(current)
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertTrue(model.uiState.value.files.moveTargetLoading)
        release(current)
        await { !model.uiState.value.files.moveTargetLoading }
        assertTrue(model.uiState.value.files.moveTargetFolders.any { it.id == otherTarget.id })
        assertTrue(model.uiState.value.files.moveTargetFolders.none { it.id == target.id })
    }
    @Test fun oldMoveFailureCannotFinishReopenedLoading() {
        val old = gate("move-error", "/api/storage/folders", 503)
        main { model.loadMoveTargets() }; seen(old)
        main { model.closeMoveTargets() }
        val current = gate("move-current", "/api/storage/folders")
        main { model.loadMoveTargets() }; seen(current)
        val notices = messages.toList()
        release(old)
        assertTrue(model.uiState.value.files.moveTargetLoading)
        assertEquals(notices, messages.toList())
        release(current)
    }
    @Test fun serviceRoundTripDiscardsOldMoveError() {
        val old = gate("move-service", "/api/storage/folders", 503)
        main { model.loadMoveTargets() }; seen(old)
        changeService(secondary); changeService(base)
        main { model.loadMoveTargets() }
        await { !model.uiState.value.files.moveTargetLoading }
        val notices = messages.toList()
        release(old)
        assertEquals(receiver, model.uiState.value.authToken)
        assertEquals(notices, messages.toList())
    }
    @Test fun oldRenameUnauthorizedCannotExpireNewAccount() {
        renameA()
        val old = gate("rename-auth", "/api/storage/nodes/${textA.id}/rename", 401, method = "PUT")
        main { model.renameSelectedNode("Renamed-$prefix.txt") }; seen(old)
        changeAccount(); release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
    }
    @Test fun oldRenameSuccessCannotCloseNewRename() {
        renameA()
        val old = gate("rename-old", "/api/storage/nodes/${textA.id}/rename", method = "PUT")
        main { model.renameSelectedNode("Old-$prefix.txt") }; seen(old)
        main { model.clearNodeSelection(false); model.toggleNodeSelection(false, textB.id); model.beginSelectedNodeRename() }
        val current = gate("rename-current", "/api/storage/nodes/${textB.id}/rename", method = "PUT")
        main { model.renameSelectedNode("Current-$prefix.txt") }; seen(current)
        release(old)
        assertEquals(textB.id, model.uiState.value.files.renameTarget?.id)
        assertTrue(model.uiState.value.files.renameSubmitting)
        assertEquals(setOf(textB.id), model.uiState.value.files.selectedNodeIds)
        release(current)
        await { model.uiState.value.files.renameTarget == null && !model.uiState.value.files.renameSubmitting }
    }
    @Test fun currentRenameFailureKeepsTargetAndCanRetry() {
        renameA()
        val failed = gate("rename-failed", "/api/storage/nodes/${textA.id}/rename", 503, method = "PUT")
        main { model.renameSelectedNode("Retry-$prefix.txt") }; seen(failed); release(failed)
        await { !model.uiState.value.files.renameSubmitting }
        assertEquals(textA.id, model.uiState.value.files.renameTarget?.id)
        assertNotNull(model.uiState.value.files.renameError)
        main { model.renameSelectedNode("Retry-$prefix.txt") }
        await { model.uiState.value.files.renameTarget == null }
    }
    @Test fun currentMoveFailureNotifiesAndCanRetry() {
        val failed = gate("move-current-error", "/api/storage/folders", 503)
        val before = messages.size
        main { model.loadMoveTargets() }; seen(failed); release(failed)
        await { !model.uiState.value.files.moveTargetLoading && messages.size > before }
        main { model.loadMoveTargets() }
        await { !model.uiState.value.files.moveTargetLoading && model.uiState.value.files.moveTargetFolders.any { it.id == target.id } }
    }
}
