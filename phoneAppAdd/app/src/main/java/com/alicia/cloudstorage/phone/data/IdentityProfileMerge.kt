package com.alicia.cloudstorage.phone.data

/** Identity owns profile fields; the cloud projection owns space and usage values. */
internal fun mergeUpdatedIdentityProfile(identity: IdentityUser, cloud: User): User = cloud.copy(
    id = identity.id,
    phoneNumber = identity.phoneNumber.orEmpty(),
    email = identity.email,
    nickname = identity.nickname,
    avatarUrl = identity.avatarUrl,
    role = identity.role,
    status = identity.status,
    createdAt = identity.createdAt,
    appRoles = identity.appRoles,
)
