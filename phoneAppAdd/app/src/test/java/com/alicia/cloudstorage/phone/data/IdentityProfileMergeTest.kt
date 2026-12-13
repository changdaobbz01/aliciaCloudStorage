package com.alicia.cloudstorage.phone.data

import org.junit.Assert.*
import org.junit.Test

class IdentityProfileMergeTest {
    private val cloud = User(7,"13900000001","old@example.test","旧资料","cos:old","background",
        UserRole.USER,UserStatus.ACTIVE,"2026-01-01",1024,128,896,mapOf("cloud" to "USER"))
    private val identity = IdentityUser(7,"13900000002",null,null,"新资料","cos:new",1,
        UserRole.ADMIN,UserStatus.ACTIVE,"2026-01-02",mapOf("cloud" to "ADMIN"))
    @Test fun writtenIdentityFieldsWinOverAnOlderCloudProjection() {
        val updated = mergeUpdatedIdentityProfile(identity,cloud)
        assertEquals(identity.nickname,updated.nickname)
        assertEquals(identity.phoneNumber,updated.phoneNumber)
        assertEquals(identity.avatarUrl,updated.avatarUrl)
        assertEquals(identity.role,updated.role)
        assertEquals(identity.appRoles,updated.appRoles)
        assertNull(updated.email)
    }
    @Test fun spaceAndBackgroundRemainOwnedByCloud() {
        val updated = mergeUpdatedIdentityProfile(identity,cloud)
        assertEquals(cloud.storageQuotaBytes,updated.storageQuotaBytes)
        assertEquals(cloud.usedBytes,updated.usedBytes)
        assertEquals(cloud.remainingBytes,updated.remainingBytes)
        assertEquals(cloud.homeBackgroundUrl,updated.homeBackgroundUrl)
    }
    @Test fun clearedIdentityAvatarAndPhoneAreNotRestoredFromOldProjection() {
        val updated = mergeUpdatedIdentityProfile(identity.copy(phoneNumber=null,avatarUrl=null),cloud)
        assertEquals("",updated.phoneNumber)
        assertNull(updated.avatarUrl)
    }
}
