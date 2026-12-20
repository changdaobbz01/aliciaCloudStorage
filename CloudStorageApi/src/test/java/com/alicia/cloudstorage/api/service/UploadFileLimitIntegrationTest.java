package com.alicia.cloudstorage.api.service;

import com.alicia.cloudstorage.api.entity.CloudUserProfileEntity;
import com.alicia.cloudstorage.api.identity.*;
import com.alicia.cloudstorage.api.repository.*;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:upload_limits;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=create-drop","alicia.identity-token.preflight-enabled=false",
    "alicia.multipart-upload.cleanup-enabled=false","alicia.cloud-object-cleanup.enabled=false",
    "alicia.rag-execution.enabled=false","alicia.rag-index.enabled=false"})
class UploadFileLimitIntegrationTest {
    @Autowired WebApplicationContext context;
    @Autowired CloudUserProfileRepository profiles;
    @Autowired StorageNodeRepository nodes;
    @Autowired MultipartUploadPartRepository parts;
    @Autowired MultipartUploadSessionRepository sessions;
    @Autowired DirectUploadReceiptRepository receipts;
    @MockitoBean IdentityAuthGateway auth;
    @MockitoBean IdentityUserGateway users;
    @MockitoBean CosFileStorageService cos;
    MockMvc http;
    static final long GIB=1_073_741_824L;

    @BeforeEach void setup() {
        http=MockMvcBuilders.webAppContextSetup(context).build();
        receipts.deleteAll();parts.deleteAll();sessions.deleteAll();nodes.deleteAll();profiles.deleteAll();
        reset(cos,users,auth);
        when(users.getUser(anyLong())).thenAnswer(i->account(i.getArgument(0)));
        when(auth.me(anyString())).thenAnswer(i->account(Long.parseLong(i.getArgument(0,String.class).replace("Bearer user-",""))));
        for(long id:List.of(1L,2L,3L,4L)) {
            var profile=new CloudUserProfileEntity();profile.setIdentityUserId(id);profile.setStorageQuotaBytes(3*GIB);profiles.save(profile);
        }
        when(cos.uploadUserFile(anyLong(),any(),anyString())).thenAnswer(i->{
            var file=i.getArgument(1,org.springframework.web.multipart.MultipartFile.class);
            return new CosFileStorageService.StoredCosFile("fixture/"+UUID.randomUUID(),file.getContentType(),file.getSize());
        });
        when(cos.initiateMultipartUpload(anyLong(),anyString(),any(),anyLong(),anyLong())).thenAnswer(i->
            new CosFileStorageService.StoredCosMultipartUpload("fixture/"+UUID.randomUUID(),UUID.randomUUID().toString(),"text/plain",i.getArgument(3)));
        when(cos.uploadMultipartPart(anyString(),anyString(),anyInt(),anyLong(),anyBoolean(),any())).thenAnswer(i->
            new CosFileStorageService.StoredCosPart(i.getArgument(2),"fixture-etag",i.getArgument(3)));
    }

    private IdentityUserSnapshot account(Long id) {
        return new IdentityUserSnapshot(id,"1390000000"+id,null,"fixture-"+id,null,
            id==3?UserRole.ADMIN:UserRole.USER,UserStatus.ACTIVE,LocalDateTime.of(2026,12,20,0,0),
            id==4?Map.of("cloud","CLOUD_ADMIN"):Map.of());
    }
    private String settings(long quota,Long limit) {
        return "{\"storageQuotaBytes\":"+quota+(limit==null?"":",\"maxUploadFileSizeBytes\":"+limit)+"}";
    }
    private void setLimit(long limit) throws Exception {
        http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-3")
            .contentType(MediaType.APPLICATION_JSON).content(settings(3*GIB,limit))).andExpect(status().isOk());
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder plan(long size,long actor) {
        long chunk=Math.max(8*1024*1024L,(size-1)/10_000+1);
        return post("/api/storage/files/multipart").header("Authorization","Bearer user-"+actor)
            .contentType(MediaType.APPLICATION_JSON).content("{\"fileName\":\"fixture-"+UUID.randomUUID()+".txt\",\"fileSize\":"+size+
            ",\"chunkSize\":"+chunk+",\"totalChunks\":"+((size-1)/chunk+1)+",\"fingerprint\":\"fixture\",\"contentType\":\"text/plain\"}");
    }
    private String smallSession() throws Exception {
        return JsonPath.read(http.perform(plan(4,1)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),"$.uploadToken");
    }

    @Test void defaultAndChangedLimitsAreAccountScopedAndOldQuotaClientsPreserveThem() throws Exception {
        http.perform(get("/api/cloud-profile/me").header("Authorization","Bearer user-1"))
            .andExpect(jsonPath("$.maxUploadFileSizeBytes").value(GIB));
        http.perform(plan(GIB+1,1)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("1.0 GB")));
        verifyNoInteractions(cos);
        setLimit(2*GIB);
        http.perform(plan(GIB+1,1)).andExpect(status().isOk());
        http.perform(plan(GIB+1,2)).andExpect(status().isBadRequest());
        http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-3")
            .contentType(MediaType.APPLICATION_JSON).content(settings(3*GIB,null)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.maxUploadFileSizeBytes").value(2*GIB));
        assertThat(profiles.findById(1L).orElseThrow().getMaxUploadFileSizeBytes()).isEqualTo(2*GIB);
    }

    @Test void directUploadEnforcesBoundaryAndCompletedReceiptRemainsReplayableAfterLowering() throws Exception {
        setLimit(4);
        String request=UUID.randomUUID().toString();
        var file=new MockMultipartFile("file","actual.txt","text/plain",new byte[]{1,2,3,4});
        http.perform(multipart("/api/storage/files").file(file).header("Authorization","Bearer user-1").header("X-Upload-Request-Id",request)).andExpect(status().isOk());
        http.perform(multipart("/api/storage/files").file(new MockMultipartFile("file","too-large.txt","text/plain",new byte[5])).header("Authorization","Bearer user-1"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("4 B")));
        setLimit(3);clearInvocations(cos);
        http.perform(multipart("/api/storage/files").file(file).header("Authorization","Bearer user-1").header("X-Upload-Request-Id",request)).andExpect(status().isOk());
        verifyNoInteractions(cos);
        assertThat(nodes.count()).isEqualTo(1);
    }

    @Test void loweredLimitBlocksActivePartsAndCompleteButAllowsAbort() throws Exception {
        setLimit(4);String token=smallSession();setLimit(3);clearInvocations(cos);
        String path="/api/storage/files/multipart/"+token;
        http.perform(post(path+"/parts/1").header("Authorization","Bearer user-1").contentType(MediaType.APPLICATION_OCTET_STREAM).content(new byte[4])).andExpect(status().isBadRequest());
        http.perform(post(path+"/complete").header("Authorization","Bearer user-1")).andExpect(status().isBadRequest());
        verifyNoInteractions(cos);
        http.perform(get(path).header("Authorization","Bearer user-2")).andExpect(status().isBadRequest());
        http.perform(delete(path).header("Authorization","Bearer user-1")).andExpect(status().isOk());
        assertThat(nodes.count()).isZero();
    }

    @Test void multipartAtExactLimitCompletesAndQuotaStillAppliesSeparately() throws Exception {
        setLimit(4);String token=smallSession();String path="/api/storage/files/multipart/"+token;
        http.perform(post(path+"/parts/1").header("Authorization","Bearer user-1").contentType(MediaType.APPLICATION_OCTET_STREAM).content(new byte[4])).andExpect(status().isOk());
        http.perform(post(path+"/complete").header("Authorization","Bearer user-1")).andExpect(status().isOk()).andExpect(jsonPath("$.size").value(4));
        http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-3").contentType(MediaType.APPLICATION_JSON).content(settings(5,20L))).andExpect(status().isOk());
        http.perform(plan(2,1)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("剩余空间不足")));
    }

    @Test void normalUsersCannotChangeLimitsAndInvalidChangesAreRejectedAtomically() throws Exception {
        for(long actor:List.of(1L,2L))
            http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-"+actor).contentType(MediaType.APPLICATION_JSON).content(settings(3*GIB,2*GIB))).andExpect(status().isUnauthorized());
        for(long invalid:List.of(0L,-1L,Long.MAX_VALUE))
            http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-3").contentType(MediaType.APPLICATION_JSON).content(settings(2*GIB,invalid))).andExpect(status().isBadRequest());
        assertThat(profiles.findById(1L).orElseThrow().getStorageQuotaBytes()).isEqualTo(3*GIB);
        assertThat(profiles.findById(1L).orElseThrow().getMaxUploadFileSizeBytes()).isEqualTo(GIB);
        http.perform(put("/api/admin/cloud-users/1/quota").header("Authorization","Bearer user-4").contentType(MediaType.APPLICATION_JSON).content(settings(3*GIB,2*GIB)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.maxUploadFileSizeBytes").value(2*GIB));
    }
}
