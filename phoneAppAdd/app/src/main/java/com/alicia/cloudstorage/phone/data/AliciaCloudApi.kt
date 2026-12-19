package com.alicia.cloudstorage.phone.data

import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface AliciaCloudService {
    @POST("api/identity/auth/login")
    suspend fun login(
        @Body payload: LoginPayload,
    ): Response<IdentityLoginResponse>

    @POST("api/identity/auth/password-reset/email-code")
    suspend fun requestPasswordResetCode(@Body payload: EmailCodeRequest): Response<ApiMessageResponse>

    @POST("api/identity/auth/password-reset/verify")
    suspend fun verifyPasswordResetCode(@Body payload: PasswordResetCodePayload): Response<PasswordResetGrant>

    @POST("api/identity/auth/password-reset/confirm")
    suspend fun confirmPasswordReset(@Body payload: PasswordResetPayload): Response<ApiMessageResponse>

    @POST("api/identity/auth/register/email-code")
    suspend fun requestEmailRegistrationCode(
        @Body payload: EmailCodeRequest,
    ): Response<ApiMessageResponse>

    @POST("api/identity/auth/register/verify")
    suspend fun verifyEmailRegistration(
        @Body payload: VerifyEmailRegistrationPayload,
    ): Response<IdentityLoginResponse>

    @POST("api/identity/auth/token/refresh")
    suspend fun refreshToken(
        @Header("Authorization") authorization: String,
        @Body payload: RefreshTokenPayload,
    ): Response<IdentityLoginResponse>

    @POST("api/identity/auth/logout")
    suspend fun logout(
        @Header("Authorization") authorization: String,
        @Body payload: LogoutPayload,
    ): Response<ApiMessageResponse>

    @GET("api/cloud-profile/me")
    suspend fun fetchCurrentUser(
        @Header("Authorization") authorization: String,
    ): Response<User>

    @GET("api/identity/auth/me")
    suspend fun fetchIdentityUser(@Header("Authorization") authorization: String): Response<IdentityUser>

    @PUT("api/identity/auth/profile")
    suspend fun updateProfile(
        @Header("Authorization") authorization: String,
        @Body payload: UpdateProfilePayload,
    ): Response<IdentityUser>

    @Multipart
    @POST("api/cloud-profile/avatar")
    suspend fun uploadAvatar(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
    ): Response<User>

    @PUT("api/identity/auth/password")
    suspend fun changePassword(
        @Header("Authorization") authorization: String,
        @Body payload: ChangePasswordPayload,
    ): Response<ApiMessageResponse>

    @GET("api/app-package/version")
    suspend fun fetchLatestAppVersion(): Response<AppPackageVersionInfo>

    @GET("api/storage/overview")
    suspend fun fetchDriveOverview(
        @Header("Authorization") authorization: String,
    ): Response<DriveOverview>

    @GET("api/storage/usage-history")
    suspend fun fetchUsageHistory(
        @Header("Authorization") authorization: String,
        @Query("days") days: Int,
    ): Response<List<UsageHistoryPoint>>

    @GET("api/storage/nodes")
    suspend fun fetchStorageNodes(
        @Header("Authorization") authorization: String,
        @Query("parentId") parentId: Long?,
        @Query("recursive") recursive: Boolean,
        @Query("keyword") keyword: String?,
        @Query("type") type: String?,
        @Query("category") category: String?,
        @Query("page") page: Int,
        @Query("size") size: Int,
        @Query("sortBy") sortBy: String,
        @Query("sortDirection") sortDirection: String,
    ): Response<StorageNodePage>

    @GET("api/storage/trash")
    suspend fun fetchTrashNodes(
        @Header("Authorization") authorization: String,
        @Query("keyword") keyword: String?,
        @Query("type") type: String?,
        @Query("page") page: Int,
        @Query("size") size: Int,
        @Query("sortBy") sortBy: String,
        @Query("sortDirection") sortDirection: String,
    ): Response<StorageNodePage>

    @GET("api/storage/folders")
    suspend fun fetchFolders(
        @Header("Authorization") authorization: String,
    ): Response<List<StorageNode>>

    @GET("api/admin/cloud-users")
    suspend fun fetchUsers(
        @Header("Authorization") authorization: String,
    ): Response<List<User>>

    @POST("api/admin/cloud-users")
    suspend fun createUser(
        @Header("Authorization") authorization: String,
        @Body payload: CreateUserPayload,
    ): Response<User>

    @PUT("api/admin/cloud-users/{userId}/quota")
    suspend fun updateUserQuota(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: Long,
        @Body payload: UpdateUserStorageQuotaPayload,
    ): Response<User>

    @PUT("api/identity/admin/users/{userId}/password")
    suspend fun resetUserPassword(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: Long,
        @Body payload: ResetUserPasswordPayload,
    ): Response<ApiMessageResponse>

    @POST("api/storage/folders")
    suspend fun createFolder(
        @Header("Authorization") authorization: String,
        @Body payload: CreateFolderPayload,
    ): Response<StorageNode>

    @Multipart
    @POST("api/storage/files")
    suspend fun uploadFile(
        @Header("Authorization") authorization: String,
        @Part("parentId") parentId: RequestBody?,
        @Part file: MultipartBody.Part,
        @Header("X-Upload-Request-Id") requestId: String? = null,
    ): Response<StorageNode>

    @GET("api/storage/files/direct/{requestId}")
    suspend fun directUploadStatus(@Header("Authorization") auth: String, @Path("requestId") requestId: String): Response<DirectUploadStatus>

    @DELETE("api/storage/files/direct/{requestId}")
    suspend fun cancelDirectUpload(@Header("Authorization") auth: String, @Path("requestId") requestId: String): Response<DirectUploadStatus>

    @POST("api/storage/files/multipart")
    suspend fun createMultipart(
        @Header("Authorization") auth: String, @Body request: MultipartUploadRequest,
    ): Response<MultipartStatus>

    @GET("api/storage/files/multipart/{uploadToken}")
    suspend fun multipartStatus(
        @Header("Authorization") auth: String, @Path("uploadToken") token: String,
    ): Response<MultipartStatus>

    @POST("api/storage/files/multipart/{uploadToken}/parts/{number}")
    suspend fun uploadMultipartPart(
        @Header("Authorization") auth: String, @Path("uploadToken") token: String,
        @Path("number") number: Int, @Body part: RequestBody,
    ): Response<MultipartPart>

    @POST("api/storage/files/multipart/{uploadToken}/complete")
    suspend fun completeMultipart(
        @Header("Authorization") auth: String, @Path("uploadToken") token: String,
    ): Response<StorageNode>

    @DELETE("api/storage/files/multipart/{uploadToken}")
    suspend fun abortMultipart(
        @Header("Authorization") auth: String, @Path("uploadToken") token: String,
    ): Response<ApiMessageResponse>

    @PUT("api/storage/nodes/{nodeId}/rename")
    suspend fun renameNode(
        @Header("Authorization") authorization: String,
        @Path("nodeId") nodeId: Long,
        @Body payload: RenameNodePayload,
    ): Response<StorageNode>

    @PUT("api/storage/nodes/batch/rename")
    suspend fun renameNodes(
        @Header("Authorization") authorization: String,
        @Body payload: BatchRenameNodePayload,
    ): Response<List<StorageNode>>

    @PUT("api/storage/nodes/{nodeId}/move")
    suspend fun moveNode(
        @Header("Authorization") authorization: String,
        @Path("nodeId") nodeId: Long,
        @Body payload: MoveNodePayload,
    ): Response<StorageNode>

    @PUT("api/storage/nodes/batch/move")
    suspend fun moveNodes(
        @Header("Authorization") authorization: String,
        @Body payload: BatchMoveNodePayload,
    ): Response<List<StorageNode>>

    @DELETE("api/storage/nodes/{nodeId}")
    suspend fun moveNodeToTrash(
        @Header("Authorization") authorization: String,
        @Path("nodeId") nodeId: Long,
    ): Response<ApiMessageResponse>

    @POST("api/storage/nodes/batch/trash")
    suspend fun moveNodesToTrash(
        @Header("Authorization") authorization: String,
        @Body payload: BatchNodePayload,
    ): Response<ApiMessageResponse>

    @POST("api/storage/nodes/batch/trash/scoped")
    suspend fun moveScopedNodesToTrash(
        @Header("Authorization") authorization: String,
        @Body payload: ScopedTrashPayload,
    ): Response<ApiMessageResponse>

    @POST("api/storage/trash/{nodeId}/restore")
    suspend fun restoreNode(
        @Header("Authorization") authorization: String,
        @Path("nodeId") nodeId: Long,
    ): Response<StorageNode>

    @POST("api/storage/trash/batch/restore")
    suspend fun restoreNodes(
        @Header("Authorization") authorization: String,
        @Body payload: BatchNodePayload,
    ): Response<List<StorageNode>>

    @DELETE("api/storage/trash/{nodeId}")
    suspend fun permanentlyDeleteNode(
        @Header("Authorization") authorization: String,
        @Path("nodeId") nodeId: Long,
    ): Response<ApiMessageResponse>

    @POST("api/storage/trash/batch/delete")
    suspend fun permanentlyDeleteNodes(
        @Header("Authorization") authorization: String,
        @Body payload: BatchNodePayload,
    ): Response<ApiMessageResponse>

    @Streaming
    @POST("api/storage/nodes/archive")
    suspend fun downloadArchive(
        @Header("Authorization") authorization: String,
        @Body payload: BatchNodePayload,
    ): Response<ResponseBody>

    @GET("api/share-links/my")
    suspend fun fetchMyShareLinks(@Header("Authorization") authorization: String): Response<List<ShareLinkSummaryResponse>>

    @DELETE("api/share-links/{shareId}")
    suspend fun revokeShareLink(
        @Header("Authorization") authorization: String,
        @Path("shareId") shareId: Long,
    ): Response<ShareLinkSummaryResponse>

    @POST("api/share-links")
    suspend fun createShareLink(
        @Header("Authorization") authorization: String,
        @Body payload: CreateShareLinkPayload,
    ): Response<ShareLinkSummaryResponse>

    @GET("api/public/share-links/{shareCode}/status")
    suspend fun fetchPublicShareStatus(
        @Path("shareCode") shareCode: String,
    ): Response<ShareLinkStatusResponse>

    @POST("api/public/share-links/{shareCode}/verify-password")
    suspend fun verifySharePassword(
        @Path("shareCode") shareCode: String,
        @Body payload: VerifySharePasswordPayload,
    ): Response<VerifySharePasswordResponse>

    @GET("api/share-links/{shareCode}/detail")
    suspend fun fetchShareDetail(
        @Header("Authorization") authorization: String,
        @Header("X-Share-Access-Token") shareAccessToken: String?,
        @Path("shareCode") shareCode: String,
    ): Response<ShareLinkDetailResponse>

    @POST("api/share-links/{shareCode}/save")
    suspend fun saveShareToDrive(
        @Header("Authorization") authorization: String,
        @Header("X-Share-Access-Token") shareAccessToken: String?,
        @Path("shareCode") shareCode: String,
        @Body payload: SaveShareLinkPayload,
    ): Response<List<StorageNode>>

    @Streaming
    @POST("api/share-links/{shareCode}/nodes/archive")
    suspend fun downloadShareArchive(
        @Header("Authorization") authorization: String,
        @Header("X-Share-Access-Token") shareAccessToken: String?,
        @Path("shareCode") shareCode: String,
        @Body payload: BatchNodePayload,
    ): Response<ResponseBody>

    @Streaming
    @GET("api/storage/files/{fileId}/download")
    suspend fun downloadFile(
        @Header("Authorization") authorization: String,
        @Path("fileId") fileId: Long,
    ): Response<ResponseBody>

    @GET("api/storage/files/{fileId}/access-url")
    suspend fun fetchFileAccessUrl(
        @Header("Authorization") authorization: String,
        @Path("fileId") fileId: Long,
        @Query("disposition") disposition: String,
    ): Response<SignedUrlResponse>
}

class AliciaCloudServiceFactory {
    private val serviceCache = ConcurrentHashMap<String, AliciaCloudService>()

    fun serviceFor(baseUrl: String): AliciaCloudService =
        serviceCache.getOrPut(normalizedBaseUrl(baseUrl)) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }

            val okHttpClient = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .addInterceptor(logging)
                .build()

            Retrofit.Builder()
                .baseUrl(ensureTrailingSlash(baseUrl))
                .client(okHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AliciaCloudService::class.java)
        }

    private fun normalizedBaseUrl(baseUrl: String) = baseUrl.trim().removeSuffix("/")

    private fun ensureTrailingSlash(baseUrl: String) = "${normalizedBaseUrl(baseUrl)}/"
}
