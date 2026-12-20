package com.alicia.cloudstorage.api.service;

import com.alicia.cloudstorage.api.identity.IdentityUserSnapshot;
import com.alicia.cloudstorage.api.principal.PrincipalAccessException;
import com.alicia.cloudstorage.api.dto.AdminUpdateUserQuotaRequest;
import com.alicia.cloudstorage.api.dto.UserProfileResponse;
import com.alicia.cloudstorage.api.entity.CloudUserProfileEntity;
import com.alicia.cloudstorage.api.identity.UserStatus;
import com.alicia.cloudstorage.api.identity.IdentityUserGateway;
import com.alicia.cloudstorage.api.repository.CloudUserProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class CloudUserProfileService {

    private final IdentityUserGateway identityUserGateway;
    private final CloudUserProfileRepository cloudUserProfileRepository;
    private final CosFileStorageService cosFileStorageService;
    private final StorageQuotaService storageQuotaService;
    private final CloudUserProfileProvisioningService cloudUserProfileProvisioningService;

    public CloudUserProfileService(
            IdentityUserGateway identityUserGateway,
            CloudUserProfileRepository cloudUserProfileRepository,
            CosFileStorageService cosFileStorageService,
            StorageQuotaService storageQuotaService,
            CloudUserProfileProvisioningService cloudUserProfileProvisioningService
    ) {
        this.identityUserGateway = identityUserGateway;
        this.cloudUserProfileRepository = cloudUserProfileRepository;
        this.cosFileStorageService = cosFileStorageService;
        this.storageQuotaService = storageQuotaService;
        this.cloudUserProfileProvisioningService = cloudUserProfileProvisioningService;
    }

    public CloudUserProfile getCloudUserProfile(Long userId) {
        return toCloudUserProfile(requireCloudProfile(requireUser(userId)));
    }

    public UserProfileResponse getCurrentUser(IdentityUserSnapshot account) {
        if (account.status() != UserStatus.ACTIVE) {
            throw new PrincipalAccessException("当前账号已停用。");
        }

        return toUserProfile(account);
    }

    public CloudUserProfile uploadCurrentUserHomeBackground(Long userId, MultipartFile file) {
        IdentityUserSnapshot user = requireActiveUser(userId);
        CloudUserProfileEntity profile =
                cloudUserProfileProvisioningService.findExistingOrCreateUnsavedCloudProfile(user);
        String oldHomeBackgroundUrl = profile.getHomeBackgroundUrl();
        CosFileStorageService.StoredCosFile backgroundFile = cosFileStorageService.uploadUserHomeBackground(userId, file);

        profile.setHomeBackgroundUrl(toLocalHomeBackgroundReference(backgroundFile.objectKey()));
        CloudUserProfile cloudProfile = toCloudUserProfile(cloudUserProfileRepository.save(profile));
        deleteLocalHomeBackgroundQuietly(oldHomeBackgroundUrl);

        return cloudProfile;
    }

    public CosFileStorageService.PresignedCosUrl resolveUserHomeBackgroundAccessUrl(Long userId) {
        IdentityUserSnapshot user = requireUser(userId);
        String objectKey = extractLocalHomeBackgroundObjectKey(requireCloudProfile(user).getHomeBackgroundUrl());

        if (objectKey == null) {
            throw new IllegalArgumentException("Home background not found.");
        }

        return cosFileStorageService.createInlineDownloadUrl(objectKey, null, null);
    }

    public CloudUserProfile clearCurrentUserHomeBackground(Long userId) {
        IdentityUserSnapshot user = requireActiveUser(userId);
        CloudUserProfileEntity profile =
                cloudUserProfileProvisioningService.findExistingOrCreateUnsavedCloudProfile(user);
        String oldHomeBackgroundUrl = profile.getHomeBackgroundUrl();

        profile.setHomeBackgroundUrl(null);
        CloudUserProfile cloudProfile = toCloudUserProfile(cloudUserProfileRepository.save(profile));
        deleteLocalHomeBackgroundQuietly(oldHomeBackgroundUrl);

        return cloudProfile;
    }

    public CloudUserProfile updateUserStorageQuota(Long userId, AdminUpdateUserQuotaRequest request) {
        IdentityUserSnapshot user = requireUser(userId);

        CloudUserProfileEntity profile =
                cloudUserProfileProvisioningService.findExistingOrCreateUnsavedCloudProfile(user);
        long storageQuotaBytes = storageQuotaService.normalizeQuotaBytes(request.storageQuotaBytes(), "用户最大存储额度");
        storageQuotaService.validateQuotaAssignment(userId, storageQuotaBytes);

        if (request.maxUploadFileSizeBytes() != null) {
            long uploadLimit = storageQuotaService.normalizeQuotaBytes(request.maxUploadFileSizeBytes(), "单文件上传上限");
            profile.setMaxUploadFileSizeBytes(uploadLimit);
        }

        profile.setStorageQuotaBytes(storageQuotaBytes);
        return toCloudUserProfile(cloudUserProfileRepository.save(profile));
    }

    public CloudUserProfile initializeDefaultNewUserProfile(IdentityUserSnapshot account) {
        CloudUserProfileEntity profile =
                cloudUserProfileProvisioningService.findExistingOrCreateUnsavedCloudProfile(account);

        profile.setStorageQuotaBytes(storageQuotaService.getDefaultUserQuotaBytes());
        return toCloudUserProfile(cloudUserProfileRepository.save(profile));
    }

    public CloudUserProfile initializeAdminCreatedUserProfile(
            Long adminUserId,
            IdentityUserSnapshot account,
            Long requestedQuotaBytes,
            boolean inheritAdminBackground
    ) {
        CloudUserProfileEntity profile =
                cloudUserProfileProvisioningService.findExistingOrCreateUnsavedCloudProfile(account);
        profile.setStorageQuotaBytes(resolveInitialStorageQuota(requestedQuotaBytes));

        if (inheritAdminBackground) {
            String inheritedHomeBackgroundUrl = resolveInheritedHomeBackgroundUrl(adminUserId, account.id());
            if (inheritedHomeBackgroundUrl != null) {
                profile.setHomeBackgroundUrl(inheritedHomeBackgroundUrl);
            }
        }

        return toCloudUserProfile(cloudUserProfileRepository.save(profile));
    }

    private long resolveInitialStorageQuota(Long requestedQuotaBytes) {
        return requestedQuotaBytes == null
                ? storageQuotaService.getDefaultUserQuotaBytes()
                : storageQuotaService.normalizeQuotaBytes(requestedQuotaBytes, "用户最大存储额度");
    }

    public UserProfileResponse toUserProfile(IdentityUserSnapshot account) {
        return toUserProfile(account, getCloudUserProfile(account.id()));
    }

    public UserProfileResponse toUserProfile(IdentityUserSnapshot account, CloudUserProfile cloudProfile) {
        long usedBytes = account.id() == null ? 0L : storageQuotaService.getUsedBytes(account.id());
        long quotaBytes = cloudProfile.storageQuotaBytes() == null
                ? storageQuotaService.getDefaultUserQuotaBytes()
                : cloudProfile.storageQuotaBytes();

        return new UserProfileResponse(
                account.id(),
                account.phoneNumberOrEmpty(),
                account.email(),
                account.nickname(),
                account.avatarUrl(),
                cloudProfile.homeBackgroundUrl(),
                account.role().name(),
                account.status().name(),
                account.createdAt(),
                quotaBytes,
                usedBytes,
                Math.max(0L, quotaBytes - usedBytes),
                account.appRoles(),
                cloudProfile.maxUploadFileSizeBytes()
        );
    }

    private IdentityUserSnapshot requireActiveUser(Long userId) {
        IdentityUserSnapshot user = requireUser(userId);

        if (user.status() != UserStatus.ACTIVE) {
            throw new PrincipalAccessException("当前账号已停用。");
        }

        return user;
    }

    private IdentityUserSnapshot requireUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("用户不存在。");
        }

        return identityUserGateway.getUser(userId);
    }

    private CloudUserProfileEntity requireCloudProfile(IdentityUserSnapshot user) {
        return cloudUserProfileProvisioningService.ensureCloudProfile(user);
    }

    private CloudUserProfile toCloudUserProfile(CloudUserProfileEntity profile) {
        return new CloudUserProfile(
                profile.getIdentityUserId(),
                profile.getHomeBackgroundUrl(),
                profile.getStorageQuotaBytes(),
                profile.getMaxUploadFileSizeBytes()
        );
    }

    private String resolveInheritedHomeBackgroundUrl(Long adminUserId, Long targetUserId) {
        IdentityUserSnapshot adminUser = requireActiveUser(adminUserId);
        String sourceHomeBackgroundUrl = requireCloudProfile(adminUser).getHomeBackgroundUrl();
        if (sourceHomeBackgroundUrl == null || sourceHomeBackgroundUrl.isBlank()) {
            return null;
        }

        String sourceObjectKey = extractLocalHomeBackgroundObjectKey(sourceHomeBackgroundUrl);
        if (sourceObjectKey == null) {
            return sourceHomeBackgroundUrl;
        }

        CosFileStorageService.StoredCosFile duplicatedBackground =
                cosFileStorageService.duplicateUserHomeBackground(targetUserId, sourceObjectKey);
        return toLocalHomeBackgroundReference(duplicatedBackground.objectKey());
    }

    private String toLocalHomeBackgroundReference(String objectKey) {
        return "cosbg:" + objectKey;
    }

    private String extractLocalHomeBackgroundObjectKey(String homeBackgroundUrl) {
        if (homeBackgroundUrl == null || !homeBackgroundUrl.startsWith("cosbg:")) {
            return null;
        }

        String objectKey = homeBackgroundUrl.substring("cosbg:".length()).trim();
        return objectKey.isBlank() ? null : objectKey;
    }

    private void deleteLocalHomeBackgroundQuietly(String homeBackgroundUrl) {
        String objectKey = extractLocalHomeBackgroundObjectKey(homeBackgroundUrl);

        if (objectKey != null) {
            cosFileStorageService.deleteObjectQuietly(objectKey);
        }
    }

    public record CloudUserProfile(
            Long userId,
            String homeBackgroundUrl,
            Long storageQuotaBytes,
            Long maxUploadFileSizeBytes
    ) {
        public CloudUserProfile(Long userId, String homeBackgroundUrl, Long storageQuotaBytes) {
            this(userId, homeBackgroundUrl, storageQuotaBytes, StorageQuotaService.DEFAULT_MAX_UPLOAD_FILE_SIZE_BYTES);
        }
    }
}
