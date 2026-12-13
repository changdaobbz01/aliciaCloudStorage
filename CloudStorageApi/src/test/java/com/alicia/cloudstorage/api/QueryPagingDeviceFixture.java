package com.alicia.cloudstorage.api;

import com.alicia.cloudstorage.api.entity.NodeType;
import com.alicia.cloudstorage.api.entity.StorageNode;
import com.alicia.cloudstorage.api.identity.UserRole;
import com.alicia.cloudstorage.api.principal.AuthenticatedPrincipal;
import com.alicia.cloudstorage.api.principal.CurrentPrincipal;
import com.alicia.cloudstorage.api.principal.CurrentPrincipalService;
import com.alicia.cloudstorage.api.repository.StorageNodeRepository;
import com.alicia.cloudstorage.api.service.CosFileStorageService;
import com.alicia.cloudstorage.api.service.StorageQuotaAccount;
import com.alicia.cloudstorage.api.service.StorageQuotaAccountReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "query.fixture.dir", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
    "server.address=127.0.0.1", "server.port=18788",
    "spring.datasource.url=jdbc:h2:mem:querypaging;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "alicia.identity-api.base-url=http://127.0.0.1:18789", "alicia.identity-token.preflight-enabled=false",
    "alicia.multipart-upload.cleanup-enabled=false", "alicia.rag-execution.enabled=false",
    "alicia.rag-index.enabled=false"
})
class QueryPagingDeviceFixture {
    @MockitoBean CurrentPrincipalService identity;
    @MockitoBean StorageQuotaAccountReader accounts;
    @MockitoBean CosFileStorageService storage;
    @Autowired StorageNodeRepository nodes;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void serveFrozenDirectoryContents() throws Exception {
        var directory = Path.of(System.getProperty("query.fixture.dir"));
        when(identity.requireAuthenticatedPrincipal("Bearer isolated-device"))
            .thenReturn(new AuthenticatedPrincipal(new CurrentPrincipal(87L, UserRole.USER), null));
        when(accounts.requireAccount(87L)).thenReturn(new StorageQuotaAccount(87L, UserRole.USER, null));

        long first = insert(null, "query-205", NodeType.FOLDER);
        long second = insert(null, "query-other", NodeType.FOLDER);
        assertEquals(1L, first);
        assertEquals(2L, second);
        for (int group = 0; group < 4; group++) {
            for (int number = 205; number >= 1; number--) {
                boolean file = group % 2 == 0;
                String prefix = switch (group) { case 0 -> "sample"; case 1 -> "dir"; case 2 -> "trash"; default -> "deleted-dir"; };
                String name = prefix + "-%03d".formatted(number) + (file ? ".txt" : "");
                long id = insert(group < 2 ? (group == 0 ? first : second) : null, name, file ? NodeType.FILE : NodeType.FOLDER);
                var date = java.time.LocalDateTime.of(2026, 1, 1, 0, 0);
                jdbc.update("update storage_node set file_size=?, updated_at=?, is_deleted=?, deleted_at=?, deleted_by=? where id=?",
                    file ? ((number * 73) % 205 + 1) * 1024L : 0L,
                    date.plusSeconds((number * 31) % 205), group >= 2,
                    group >= 2 ? date.plusSeconds(number) : null, group >= 2 ? 87L : null, id);
            }
        }

        Files.createFile(directory.resolve("ready"));
        long deadline = System.nanoTime() + Duration.ofMinutes(20).toNanos();
        while (!Files.exists(directory.resolve("stop"))) {
            if (System.nanoTime() >= deadline) throw new IllegalStateException("Device fixture timed out");
            Thread.sleep(250);
        }
    }

    private long insert(Long parent, String name, NodeType type) {
        var node = new StorageNode();
        node.setOwnerId(87L);
        node.setParentId(parent);
        node.setNodeName(name);
        node.setNodeType(type);
        node.setFileSize(type == NodeType.FOLDER ? 0L : 72L);
        if (type == NodeType.FILE) {
            node.setFileExtension("txt");
            node.setMimeType("text/plain");
            node.setStoragePath("fixture/" + name);
        }
        return nodes.save(node).getId();
    }
}
