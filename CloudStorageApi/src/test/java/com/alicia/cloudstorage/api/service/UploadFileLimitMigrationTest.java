package com.alicia.cloudstorage.api.service;

import java.sql.DriverManager;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import static org.assertj.core.api.Assertions.assertThat;

class UploadFileLimitMigrationTest {
    @Test void v22BackfillsExistingAccountsAndDefaultsNewRowsWithoutChangingQuota() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:h2:mem:upload_limit_v22;MODE=MySQL","sa","");var sql=connection.createStatement()) {
            sql.execute("CREATE TABLE cloud_user_profile(identity_user_id BIGINT PRIMARY KEY, storage_quota_bytes BIGINT NOT NULL)");
            sql.execute("INSERT INTO cloud_user_profile VALUES(1,53687091200),(2,2147483648)");
            sql.execute(new ClassPathResource("db/migration/V22__add_user_upload_file_limit.sql").getContentAsString(StandardCharsets.UTF_8));
            sql.execute("INSERT INTO cloud_user_profile(identity_user_id,storage_quota_bytes) VALUES(3,4096)");
            try(var rows=sql.executeQuery("SELECT storage_quota_bytes,max_upload_file_size_bytes FROM cloud_user_profile ORDER BY identity_user_id")) {
                for(long quota:new long[]{53_687_091_200L,2_147_483_648L,4096L}) {
                    assertThat(rows.next()).isTrue();assertThat(rows.getLong(1)).isEqualTo(quota);assertThat(rows.getLong(2)).isEqualTo(1_073_741_824L);
                }
                assertThat(rows.next()).isFalse();
            }
        }
    }
}
