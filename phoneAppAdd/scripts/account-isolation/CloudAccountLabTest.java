package com.alicia.cloudstorage.api;

import com.alicia.cloudstorage.api.service.CosFileStorageService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named="account.lab.dir", matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
    "server.address=127.0.0.1","server.port=18964",
    "spring.datasource.url=jdbc:h2:mem:account_cloud;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=create-drop","alicia.identity-api.base-url=http://127.0.0.1:18962",
    "alicia.identity-current-user-cache.enabled=false","alicia.identity-token.preflight-enabled=false",
    "alicia.storage.default-user-quota-bytes=1073741824","alicia.storage.total-space-bytes=10995116277760",
    "alicia.multipart-upload.cleanup-enabled=false","alicia.rag-execution.enabled=false","alicia.rag-index.enabled=false"})
class CloudAccountLabTest {
    @MockitoBean CosFileStorageService cos;
    @Test void serve() throws Exception {
        var root=Path.of(System.getProperty("account.lab.dir"));
        var dir=Files.createTempDirectory(root,"objects-");
        org.mockito.stubbing.Answer<CosFileStorageService.StoredCosFile> store=i->{
            var key=UUID.randomUUID().toString();
            var file=i.getArgument(1,org.springframework.web.multipart.MultipartFile.class);
            var obj=Files.createDirectory(dir.resolve(key)).resolve("final");
            try(var input=file.getInputStream()){Files.copy(input,obj);}
            return new CosFileStorageService.StoredCosFile(key,file.getContentType(),Files.size(obj));
        };
        when(cos.uploadUserAvatar(anyLong(),any())).thenAnswer(store);
        when(cos.uploadUserFile(anyLong(),any(),anyString())).thenAnswer(store);
        when(cos.createInlineDownloadUrl(anyString(),any(),any())).thenAnswer(i->new CosFileStorageService.PresignedCosUrl("http://127.0.0.1:18965/object/"+i.getArgument(0),System.currentTimeMillis()+60000));
        when(cos.createAttachmentDownloadUrl(anyString(),any(),anyString())).thenAnswer(i->new CosFileStorageService.PresignedCosUrl("http://127.0.0.1:18965/object/"+i.getArgument(0),System.currentTimeMillis()+60000));
        when(cos.openFileStream(anyString())).thenAnswer(i->{var obj=dir.resolve(i.getArgument(0,String.class)).resolve("final");return new CosFileStorageService.DownloadedCosFile(Files.newInputStream(obj),"application/octet-stream",Files.size(obj));});
        doAnswer(i->{var obj=dir.resolve(i.getArgument(0,String.class));Files.deleteIfExists(obj.resolve("final"));Files.deleteIfExists(obj);return null;}).when(cos).deleteObjectQuietly(anyString());
        Files.writeString(root.resolve("cloud-ready"),"ready");
        for(int i=0;i<43200&&!Files.exists(root.resolve("stop"));i++)Thread.sleep(1000);
    }
}
