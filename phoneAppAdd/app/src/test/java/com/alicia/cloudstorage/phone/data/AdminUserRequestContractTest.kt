package com.alicia.cloudstorage.phone.data

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminUserRequestContractTest {
    @Test fun `creating an account sends the required background choice`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{
                "id":7,"phoneNumber":"13900000107","nickname":"Fixture",
                "role":"USER","status":"ACTIVE","createdAt":"2026-12-13T00:00:00",
                "storageQuotaBytes":1073741824,"usedBytes":0,"remainingBytes":1073741824
            }"""))
            val created = AliciaRepository().createUser(
                baseUrl = server.url("/").toString(), token = "fixture-token",
                phoneNumber = "13900000107", nickname = "Fixture", password = "Fixture-password-01",
                role = UserRole.USER, storageQuotaBytes = 1073741824L,
            )
            val request = server.takeRequest()
            val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            assertEquals("POST", request.method)
            assertEquals("/api/admin/cloud-users", request.path)
            assertTrue("Cloud API requires the boolean even when disabled", body.has("inheritAdminBackground"))
            assertFalse(body.get("inheritAdminBackground").asBoolean)
            assertEquals(1073741824L, body.get("storageQuotaBytes").asLong)
            assertEquals(7L, created.id)
        }
    }
}
