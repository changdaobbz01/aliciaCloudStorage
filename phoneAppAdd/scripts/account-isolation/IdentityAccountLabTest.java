package com.alicia.cloudstorage.identity;

import com.alicia.cloudstorage.identity.dto.AdminCreateIdentityUserRequest;
import com.alicia.cloudstorage.identity.entity.IdentityUser;
import com.alicia.cloudstorage.identity.entity.IdentityUserRole;
import com.alicia.cloudstorage.identity.repository.IdentityUserRepository;
import java.util.concurrent.ConcurrentHashMap;
import com.alicia.cloudstorage.identity.service.IdentityUserCreationService;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.*;

@EnabledIfSystemProperty(named="account.lab.dir", matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
    "server.address=127.0.0.1","server.port=18962",
    "spring.datasource.url=jdbc:h2:mem:account_identity;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=create-drop","alicia.mail.enabled=false",
    "alicia.auth.token-secret=isolated-account-lab-not-for-production-20261213",
    "alicia.bootstrap-admin.phone=","alicia.bootstrap-admin.password="})
@Import(IdentityAccountLabTest.Control.class)
class IdentityAccountLabTest {
    @Autowired JdbcTemplate jdbc;
    @Test void serve() throws Exception {
        // JPA creates the entity tables; refresh sessions and audit use JDBC and the V1 schema.
        String baseline=new ClassPathResource("db/identity-migration/V1__identity_schema_baseline.sql").getContentAsString(StandardCharsets.UTF_8);
        var tables=Pattern.compile("CREATE TABLE IF NOT EXISTS identity_(?:audit_log|refresh_token) \\([\\s\\S]*?\\);").matcher(baseline);
        int count=0;
        while(tables.find()){jdbc.execute(tables.group());count++;}
        if(count!=2)throw new IllegalStateException("Expected both JDBC table definitions from Identity V1 migration");
        // H2 returns timestamp defaults as generated keys too; this service explicitly writes issued_at.
        jdbc.execute("ALTER TABLE identity_refresh_token ALTER COLUMN issued_at DROP DEFAULT");
        var indexes=Pattern.compile("CREATE (?:UNIQUE )?INDEX [^']+ ON identity_(?:audit_log|refresh_token) \\([^']+\\)").matcher(baseline);
        while(indexes.find())jdbc.execute(indexes.group());
        var dir=Path.of(System.getProperty("account.lab.dir"));
        Files.createDirectories(dir);Files.writeString(dir.resolve("identity-ready"),"ready");
        for(int i=0;i<43200&&!Files.exists(dir.resolve("stop"));i++)Thread.sleep(1000);
    }
    @RestController
    static class Control {
        private final IdentityUserCreationService creation;
        private final IdentityUserRepository users;
        private final Set<Long> seeded=ConcurrentHashMap.newKeySet();
        private final AtomicLong sequence=new AtomicLong();
        Control(IdentityUserCreationService creation,IdentityUserRepository users){this.creation=creation;this.users=users;}
        @PostMapping("/lab/seed")
        Map<String,Object> seed(){
            long n=sequence.incrementAndGet();
            var result=new LinkedHashMap<String,Object>();
            String[] names={"receiver","other","admin","admin2"};
            String[] titles={"资料验收账号","另一验收账号","隔离管理员","另一管理员"};
            for(int i=0;i<4;i++){
                String phone=Long.toString(13900000000L+n*10+i);
                IdentityUser user=i>=2
                    ?creation.createBootstrapAdmin(phone,"LabFixture123!",titles[i],null)
                    :creation.createAdminManagedUser(new AdminCreateIdentityUserRequest(phone,null,titles[i],null,"LabFixture123!","USER"));
                result.put(names[i],Map.of("id",user.getId(),"identifier",phone,"nickname",user.getNickname()));
                seeded.add(user.getId());
            }
            result.put("sequence",n);
            return result;
        }
        @PostMapping("/lab/demote/{userId}")
        Map<String,Object> demote(@PathVariable Long userId){
            if(!seeded.contains(userId))throw new IllegalArgumentException("Only disposable seeded users may be changed");
            var user=users.findById(userId).orElseThrow();
            user.setRole(IdentityUserRole.USER);users.save(user);
            return Map.of("id",userId,"role","USER");
        }
    }
}
