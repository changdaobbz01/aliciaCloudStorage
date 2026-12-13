package com.alicia.cloudstorage.api;

import com.alicia.cloudstorage.api.service.*;
import com.alicia.cloudstorage.api.principal.*;
import com.alicia.cloudstorage.api.identity.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="lab.dir", matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
 "server.address=127.0.0.1","server.port=18764","spring.datasource.url=jdbc:h2:mem:incoming_share;MODE=MySQL;DB_CLOSE_DELAY=-1",
 "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
 "spring.jpa.hibernate.ddl-auto=create-drop","alicia.identity-api.base-url=http://127.0.0.1:18765",
 "alicia.multipart-upload.cleanup-enabled=false","alicia.identity-token.preflight-enabled=false",
 "alicia.rag-execution.enabled=false","alicia.rag-index.enabled=false"})
class IsolatedIncomingShareLabTest {
 @MockitoBean CurrentPrincipalService identity;
 @MockitoBean StorageQuotaAccountReader accounts;
 @MockitoBean IdentityUserGateway users;
 @MockitoBean CosFileStorageService cos;
 @Test void serveDevice() throws Exception {
  var root=Path.of(System.getProperty("lab.dir"));
  var dir=Files.createTempDirectory(root,"objects-");
  when(identity.requireAuthenticatedPrincipal(anyString())).thenAnswer(i->{
   String token=i.getArgument(0);
   long id=switch(token){case "Bearer isolated-owner"->87L;case "Bearer isolated-receiver"->88L;case "Bearer isolated-other"->89L;case "Bearer isolated-empty"->90L;default->throw new IllegalArgumentException("isolated fixture token required");};
   return new AuthenticatedPrincipal(new CurrentPrincipal(id,UserRole.USER),null);
  });
  when(accounts.requireAccount(anyLong())).thenAnswer(i->new StorageQuotaAccount(i.getArgument(0),UserRole.USER,1000000000L));
  when(users.getUser(anyLong())).thenAnswer(i->new IdentityUserSnapshot(i.getArgument(0),"fixture",null,"Share fixture",null,UserRole.USER,UserStatus.ACTIVE,LocalDateTime.of(2026,12,13,10,0)));
  when(cos.uploadUserFile(anyLong(),any(),anyString())).thenAnswer(i->{
   var key=UUID.randomUUID().toString();var file=i.getArgument(1,org.springframework.web.multipart.MultipartFile.class);
   var obj=Files.createDirectory(dir.resolve(key)).resolve("final");
   try(var in=file.getInputStream()){Files.copy(in,obj);}
   return new CosFileStorageService.StoredCosFile(key,file.getContentType(),Files.size(obj));
  });
  when(cos.duplicateUserFile(anyLong(),anyString(),anyString())).thenAnswer(i->{
   String source=i.getArgument(1);var key=UUID.randomUUID().toString();
   var obj=Files.createDirectory(dir.resolve(key)).resolve("final");Files.copy(dir.resolve(source).resolve("final"),obj);
   return new CosFileStorageService.StoredCosFile(key,"application/octet-stream",Files.size(obj));
  });
  when(cos.createAttachmentDownloadUrl(anyString(),any(),anyString())).thenAnswer(i->new CosFileStorageService.PresignedCosUrl("http://127.0.0.1:18765/object/"+i.getArgument(0),System.currentTimeMillis()+60000));
  when(cos.createInlineDownloadUrl(anyString(),any(),any())).thenAnswer(i->new CosFileStorageService.PresignedCosUrl("http://127.0.0.1:18765/object/"+i.getArgument(0),System.currentTimeMillis()+60000));
  when(cos.openFileStream(anyString())).thenAnswer(i->{String key=i.getArgument(0);var obj=dir.resolve(key).resolve("final");return new CosFileStorageService.DownloadedCosFile(Files.newInputStream(obj),"application/octet-stream",Files.size(obj));});
  doAnswer(i->{String key=i.getArgument(0);Files.deleteIfExists(dir.resolve(key).resolve("final"));Files.deleteIfExists(dir.resolve(key));return null;}).when(cos).deleteObjectQuietly(anyString());
  Files.writeString(root.resolve("ready"),"ready");
  for(int i=0;i<3600&&!Files.exists(root.resolve("stop"));i++)Thread.sleep(1000);
 }
}
