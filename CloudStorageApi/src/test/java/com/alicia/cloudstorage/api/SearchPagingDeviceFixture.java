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

@EnabledIfSystemProperty(named = "paging.fixture.dir", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
    "server.address=127.0.0.1", "server.port=18786",
    "spring.datasource.url=jdbc:h2:mem:paging;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop",
    "alicia.identity-api.base-url=http://127.0.0.1:18787", "alicia.identity-token.preflight-enabled=false",
    "alicia.multipart-upload.cleanup-enabled=false", "alicia.rag-execution.enabled=false",
    "alicia.rag-index.enabled=false"
})
class SearchPagingDeviceFixture {
    @MockitoBean CurrentPrincipalService identity;
    @MockitoBean StorageQuotaAccountReader accounts;
    @MockitoBean CosFileStorageService storage;
    @Autowired StorageNodeRepository nodes;

    @Test
    void serveFrozenDirectoryContents() throws Exception {
        var directory = Path.of(System.getProperty("paging.fixture.dir"));
        when(identity.requireAuthenticatedPrincipal("Bearer isolated-device"))
            .thenReturn(new AuthenticatedPrincipal(new CurrentPrincipal(87L, UserRole.USER), null));
        when(accounts.requireAccount(87L)).thenReturn(new StorageQuotaAccount(87L, UserRole.USER, null));

        long first = insert(null, "paging-205", NodeType.FOLDER);
        long second = insert(null, "paging-other", NodeType.FOLDER);
        assertEquals(1L, first);
        assertEquals(2L, second);
        for (int number = 205; number >= 1; number--) {
            long parent = number % 2 == 1 || number == 2 || number == 4 ? first : second;
            assertEquals(208L - number, insert(parent, "needle-%03d.txt".formatted(number), NodeType.FILE));
        }
        assertEquals(208L, insert(first, "pivot-only-a.txt", NodeType.FILE));
        assertEquals(209L, insert(second, "pivot-only-b.txt", NodeType.FILE));
        assertEquals(210L, insert(second, "plain-only-b.txt", NodeType.FILE));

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
