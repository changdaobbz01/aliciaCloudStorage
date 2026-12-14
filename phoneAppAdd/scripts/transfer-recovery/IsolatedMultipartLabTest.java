package com.alicia.cloudstorage.api;
import com.alicia.cloudstorage.api.service.*;
import com.alicia.cloudstorage.api.principal.*;
import com.alicia.cloudstorage.api.identity.UserRole;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="lab.dir", matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
 "server.address=127.0.0.1","server.port=18764","spring.datasource.url=jdbc:h2:mem:multipart;MODE=MySQL;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
 "spring.jpa.hibernate.ddl-auto=create-drop","alicia.identity-api.base-url=http://127.0.0.1:18765",
 "alicia.multipart-upload.cleanup-enabled=false","alicia.identity-token.preflight-enabled=false",
 "alicia.rag-execution.enabled=false","alicia.rag-index.enabled=false"})
class IsolatedMultipartLabTest {
 @MockitoBean CurrentPrincipalService identity;
 @MockitoBean StorageQuotaAccountReader accounts;
 @MockitoBean CosFileStorageService cos;
 @Test void serveDevice() throws Exception {
  var root=Path.of(System.getProperty("lab.dir")); var dir=Files.createTempDirectory(root,"objects-");
  when(identity.requireAuthenticatedPrincipal("Bearer isolated-device")).thenReturn(new AuthenticatedPrincipal(new CurrentPrincipal(87L,UserRole.USER),null));
  when(accounts.requireAccount(87L)).thenReturn(new StorageQuotaAccount(87L,UserRole.USER,null));
  when(cos.uploadUserFile(eq(87L),any(),anyString())).thenAnswer(i->{
    var key=UUID.randomUUID().toString();var obj=Files.createDirectory(dir.resolve(key)).resolve("final");
    var file=i.getArgument(1,org.springframework.web.multipart.MultipartFile.class);
    try(var in=file.getInputStream()){Files.copy(in,obj);}
    return new CosFileStorageService.StoredCosFile(key,file.getContentType(),Files.size(obj));});
  when(cos.createAttachmentDownloadUrl(anyString(),any(),anyString())).thenAnswer(i->{
    String key=i.getArgument(0);return new CosFileStorageService.PresignedCosUrl("http://127.0.0.1:18765/object/"+key,System.currentTimeMillis()+60000);});
  when(cos.initiateMultipartUpload(eq(87L),anyString(),any(),anyLong(),anyLong())).thenAnswer(i->{
    var key=UUID.randomUUID().toString();Files.createDirectory(dir.resolve(key));
    return new CosFileStorageService.StoredCosMultipartUpload(key,key,"application/octet-stream",i.getArgument(3,Long.class));});
  when(cos.uploadMultipartPart(anyString(),anyString(),anyInt(),anyLong(),anyBoolean(),any())).thenAnswer(i->{
    String key=i.getArgument(0); int n=i.getArgument(2); InputStream in=i.getArgument(5);
    var bytes=Files.copy(in,dir.resolve(key).resolve(""+n),StandardCopyOption.REPLACE_EXISTING);
    if(bytes!=i.getArgument(3,Long.class)) throw new IOException("part length mismatch");
    return new CosFileStorageService.StoredCosPart(n,"part-"+n,bytes);});
  doAnswer(i->{String key=i.getArgument(0); List<CosFileStorageService.StoredCosPart> parts=i.getArgument(2);
    try(var out=Files.newOutputStream(dir.resolve(key).resolve("final"))){for(var p:parts)Files.copy(dir.resolve(key).resolve(""+p.partNumber()),out);}return null;
  }).when(cos).completeMultipartUpload(anyString(),anyString(),anyList());
  doAnswer(i->{String key=i.getArgument(0); try(var paths=Files.list(dir.resolve(key))){for(var p:paths.toList())Files.delete(p);}return null;
  }).when(cos).abortMultipartUploadQuietly(anyString(),anyString());
  when(cos.openFileStream(anyString())).thenAnswer(i->{String key=i.getArgument(0);var p=dir.resolve(key).resolve("final");
    return new CosFileStorageService.DownloadedCosFile(Files.newInputStream(p),"application/octet-stream",Files.size(p));});
  Files.writeString(root.resolve("ready"),"ready");
  for(int i=0;i<2400 && !Files.exists(root.resolve("stop"));i++)Thread.sleep(1000);
 }
}
