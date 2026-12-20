package com.alicia.cloudstorage.api.service;

import com.alicia.cloudstorage.api.identity.IdentityUserSnapshot;
import com.alicia.cloudstorage.api.entity.CloudUserProfileEntity;
import com.alicia.cloudstorage.api.identity.IdentityUserGateway;
import com.alicia.cloudstorage.api.repository.CloudUserProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CloudProfileStorageQuotaAccountReader implements StorageQuotaAccountReader {

    private final IdentityUserGateway identityUserGateway;
    private final CloudUserProfileRepository cloudUserProfileRepository;

    /**
     * 身份服务提供用户和角色，云盘 profile 拥有存储额度。
     */
    public CloudProfileStorageQuotaAccountReader(
            IdentityUserGateway identityUserGateway,
            CloudUserProfileRepository cloudUserProfileRepository
    ) {
        this.identityUserGateway = identityUserGateway;
        this.cloudUserProfileRepository = cloudUserProfileRepository;
    }

    @Override
    public StorageQuotaAccount requireAccount(Long userId) {
        IdentityUserSnapshot account = identityUserGateway.getUser(userId);
        CloudUserProfileEntity profile = cloudUserProfileRepository.findById(userId).orElse(null);
        return new StorageQuotaAccount(account.id(), account.role(), account.appRoles(),
                profile == null ? null : profile.getStorageQuotaBytes(),
                profile == null ? null : profile.getMaxUploadFileSizeBytes());
    }

    @Override
    public long getTotalAllocatedQuotaBytes() {
        Long allocatedBytes = cloudUserProfileRepository.sumStorageQuotaBytes();
        return allocatedBytes == null ? 0L : allocatedBytes;
    }
}
