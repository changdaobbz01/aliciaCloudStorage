package com.alicia.cloudstorage.phone.ui

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HomeIsolationTest : AsyncIsolationFixture() {
    @Test fun newerRefreshKeepsItsRecentFileSnapshot() = runBlocking {
        val old = gate("home-snapshot", "/api/storage/nodes")
        main { model.refreshCurrentTab() }; seen(old)
        val name = "Latest-$prefix.txt"
        repo.renameNode(base, receiver, textA.id, name)
        main { model.refreshCurrentTab() }
        await { !model.uiState.value.home.loading && model.uiState.value.home.recentNodes.any { it.name == name } }
        release(old)
        assertTrue(model.uiState.value.home.recentNodes.any { it.name == name })
    }

    @Test fun oldUnauthorizedCannotExpireNewAccount() {
        val old = gate("home-auth", "/api/storage/overview", 401)
        main { model.refreshCurrentTab() }; seen(old)
        changeAccount()
        val notices = messages.toList()
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertEquals(other, model.uiState.value.authToken)
        assertEquals(notices, messages.toList())
        assertNull(model.uiState.value.home.error)
    }

    @Test fun oldErrorCannotFinishTheNewLoadingState() {
        val old = gate("home-error", "/api/storage/overview", 503)
        main { model.refreshCurrentTab() }; seen(old)
        val current = gate("home-current", "/api/storage/overview")
        main { model.refreshCurrentTab() }; seen(current)
        release(old)
        assertTrue(model.uiState.value.home.loading)
        assertNull(model.uiState.value.home.error)
        release(current)
        await { !model.uiState.value.home.loading }
        assertNull(model.uiState.value.home.error)
    }

    @Test fun serviceSwitchDiscardsOldError() {
        val old = gate("home-service", "/api/storage/overview", 503)
        main { model.refreshCurrentTab() }; seen(old)
        changeService(secondary)
        await { model.uiState.value.home.overview != null }
        release(old)
        assertEquals(secondary, model.uiState.value.baseUrl)
        assertNull(model.uiState.value.home.error)
    }

    @Test fun roundTripToTheSameTokenStillInvalidatesOldSnapshot() = runBlocking {
        val old = gate("home-round-trip", "/api/storage/nodes")
        main { model.refreshCurrentTab() }; seen(old)
        changeAccount()
        val name = "RoundTrip-$prefix.txt"
        repo.renameNode(base, receiver, textA.id, name)
        changeAccount("receiver")
        await { model.uiState.value.home.recentNodes.any { it.name == name } }
        release(old)
        assertEquals(receiver, model.uiState.value.authToken)
        assertTrue(model.uiState.value.home.recentNodes.any { it.name == name })
    }

    @Test fun currentFailureShowsErrorAndCanRetry() {
        val failed = gate("home-current-failure", "/api/storage/overview", 503)
        main { model.refreshCurrentTab() }; seen(failed); release(failed)
        await { !model.uiState.value.home.loading && model.uiState.value.home.error != null }
        assertEquals(88L, model.uiState.value.currentUser?.id)
        main { model.refreshCurrentTab() }
        await { !model.uiState.value.home.loading && model.uiState.value.home.error == null }
        assertNotNull(model.uiState.value.home.overview)
    }
}
