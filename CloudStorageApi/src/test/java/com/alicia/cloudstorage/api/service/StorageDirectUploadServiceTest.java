package com.alicia.cloudstorage.api.service;

import com.alicia.cloudstorage.api.dto.*;
import com.alicia.cloudstorage.api.entity.*;
import com.alicia.cloudstorage.api.repository.*;
import com.alicia.cloudstorage.api.storage.StorageNodeEventPublisher;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:direct_upload_tests;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=create-drop", "alicia.multipart-upload.cleanup-enabled=false",
    "alicia.cloud-object-cleanup.enabled=false", "alicia.rag-execution.enabled=false", "alicia.rag-index.enabled=false"
})
class StorageDirectUploadServiceTest {
    @DynamicPropertySource static void optionalLocalMysql(DynamicPropertyRegistry registry) {
        String url = System.getenv("DIRECT_UPLOAD_TEST_MYSQL_URL");
        if (url == null || url.isBlank()) return;
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> System.getenv("DIRECT_UPLOAD_TEST_MYSQL_PASSWORD"));
    }
    @Autowired StorageDirectUploadService service;
    @Autowired StorageCommandService commands;
    @Autowired DirectUploadReceiptRepository receipts;
    @Autowired StorageNodeRepository nodes;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @MockitoBean CosFileStorageService cos;
    @MockitoBean StorageQuotaService quota;
    @MockitoBean StorageNodeEventPublisher events;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final AtomicInteger writes = new AtomicInteger();

    @BeforeEach void setup() throws Exception {
        receipts.deleteAll(); nodes.deleteAll(); objects.clear(); writes.set(0); reset(cos, events);
        when(cos.uploadUserFile(anyLong(), any(), anyString())).thenAnswer(i -> store(i.getArgument(1)));
        doAnswer(i -> { objects.remove(i.getArgument(0)); return null; }).when(cos).deleteObject(anyString());
        doAnswer(i -> { objects.remove(i.getArgument(0)); return null; }).when(cos).deleteObjectQuietly(anyString());
    }
    private CosFileStorageService.StoredCosFile store(org.springframework.web.multipart.MultipartFile file) throws Exception {
        String key = UUID.randomUUID().toString(); byte[] bytes = file.getBytes();
        objects.put(key, bytes); writes.incrementAndGet();
        return new CosFileStorageService.StoredCosFile(key, file.getContentType(), bytes.length);
    }
    private static String id() { return UUID.randomUUID().toString(); }
    private static MockMultipartFile file() { return file("small.txt", "same content", "text/plain"); }
    private static MockMultipartFile file(String name, String bytes, String type) {
        return new MockMultipartFile("file", name, type, bytes.getBytes(StandardCharsets.UTF_8));
    }

    @Test void replayReturnsTheCommittedNodeWithoutAnotherObjectOrQuotaCheck() {
        String id = id(); var first = service.upload(1L, null, file(), id);
        clearInvocations(quota);
        var second = service.upload(1L, null, file(), id);
        assertEquals(first.id(), second.id()); assertEquals(1, objects.size()); assertEquals(1, writes.get());
        verifyNoInteractions(quota); assertEquals("COMPLETED", service.status(1L, id).status());
    }

    @Test void concurrentSameAttemptCommitsExactlyOneNodeAndObject() throws Exception {
        String id = id(); var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(6)) {
            List<Future<StorageNodeSummaryResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 6; i++) futures.add(executor.submit(() -> { start.await(); return service.upload(1L, null, file(), id); }));
            start.countDown(); Set<Long> ids = new HashSet<>();
            for (var f : futures) ids.add(f.get(15, TimeUnit.SECONDS).id());
            assertEquals(1, ids.size()); assertEquals(1, objects.size()); assertEquals(1, writes.get());
        }
    }

    @Test void differentContentNameTypeOrDirectoryCannotReuseAReceipt() {
        String id = id(); service.upload(1L, null, file(), id);
        var folder = commands.createFolder(1L, new CreateFolderRequest(null, "another"));
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file("small.txt", "different", "text/plain"), id));
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file("other.txt", "same content", "text/plain"), id));
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file("small.txt", "same content", "application/octet-stream"), id));
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, folder.id(), file(), id));
        assertEquals(1, writes.get());
    }

    @Test void failedAttemptKeepsItsPlanAndCanRetryAfterDatabaseRollback() throws Exception {
        String id = id(); doThrow(new IllegalStateException("isolated COS failure"))
                .doAnswer(i -> store(i.getArgument(1))).when(cos).uploadUserFile(anyLong(), any(), anyString());
        assertThrows(IllegalStateException.class, () -> service.upload(1L, null, file(), id));
        assertEquals(0, nodes.count()); assertEquals("READY", service.status(1L, id).status());
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file("small.txt", "changed", "text/plain"), id));
        service.upload(1L, null, file(), id); assertEquals(1, objects.size()); assertEquals(1, nodes.count());
    }

    @Test void rolledBackMetadataDoesNotLeaveAnObject() {
        String id = id(); doThrow(new IllegalStateException("isolated event failure")).when(events).publishUpsert(any(StorageNode.class));
        assertThrows(IllegalStateException.class, () -> service.upload(1L, null, file(), id));
        assertEquals(0, nodes.count()); assertEquals(0, objects.size());
        assertEquals("READY", service.status(1L, id).status());
        reset(events); service.upload(1L, null, file(), id); assertEquals(1, objects.size());
    }

    @Test void receiptWriteFailureRollsBackTheNodeAndCleansItsObject() {
        String id = id();
        jdbc.execute("ALTER TABLE direct_upload_receipt ADD CONSTRAINT direct_lab_reject_commit CHECK (status <> 'COMPLETED')");
        try {
            assertThrows(RuntimeException.class, () -> service.upload(1L, null, file(), id));
            assertEquals(0, nodes.count()); assertEquals(0, objects.size());
            assertEquals("READY", service.status(1L, id).status());
        } finally {
            String product = jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
            jdbc.execute("ALTER TABLE direct_upload_receipt DROP " + (product.equals("MySQL") ? "CHECK" : "CONSTRAINT") + " direct_lab_reject_commit");
        }
        service.upload(1L, null, file(), id); assertEquals(1, nodes.count()); assertEquals(1, objects.size());
    }

    @Test void canceledAttemptRejectsADelayedPostWithoutResidualObject() {
        String id = id(); assertEquals("CANCELED", service.cancel(1L, id).status());
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file(), id));
        assertEquals("CANCELED", service.cancel(1L, id).status()); assertEquals(0, writes.get());
    }

    @Test void cancelAfterCommitReportsCompletionAndPreservesTheFile() {
        String id = id(); var created = service.upload(1L, null, file(), id);
        var canceled = service.cancel(1L, id); assertEquals("COMPLETED", canceled.status());
        assertEquals(created.id(), canceled.node().id()); assertEquals(1, objects.size());
    }

    @Test void racingCancelAndUploadHaveAConfirmedSingleOutcome() throws Exception {
        String id = id(); var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        doAnswer(i -> {
            entered.countDown(); assertTrue(release.await(10, TimeUnit.SECONDS)); return store(i.getArgument(1));
        }).when(cos).uploadUserFile(anyLong(), any(), anyString());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var upload = executor.submit(() -> service.upload(1L, null, file(), id));
            assertTrue(entered.await(10, TimeUnit.SECONDS));
            var cancel = executor.submit(() -> service.cancel(1L, id)); release.countDown();
            assertEquals(upload.get(15, TimeUnit.SECONDS).id(), cancel.get(15, TimeUnit.SECONDS).node().id());
            assertEquals(1, objects.size());
        } finally { release.countDown(); }
    }

    @Test void actorsAndIntentionalNewAttemptsAreIndependent() {
        String id = id(); var a = service.upload(1L, null, file(), id);
        assertEquals("READY", service.status(2L, id).status());
        var b = service.upload(2L, null, file(), id); assertNotEquals(a.id(), b.id());
        var newTask = service.upload(1L, null, file(), id()); assertNotEquals(a.id(), newTask.id());
        assertEquals("small (1).txt", newTask.name()); assertEquals(3, writes.get());
    }

    @Test void movingTrashingOrDeletingTheResultNeverRecreatesIt() {
        String id = id(); var result = service.upload(1L, null, file(), id);
        var n = nodes.findById(result.id()).orElseThrow(); n.setDeleted(true); nodes.saveAndFlush(n);
        assertEquals("UNAVAILABLE", service.status(1L, id).status());
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file(), id));
        nodes.deleteById(result.id()); assertEquals("UNAVAILABLE", service.status(1L, id).status());
        assertThrows(DirectUploadConflictException.class, () -> service.upload(1L, null, file(), id)); assertEquals(1, writes.get());
    }

    @Test void legacyRequestsRetainIntentionalDuplicateUploadBehavior() {
        commands.uploadFile(1L, null, file()); commands.uploadFile(1L, null, file());
        assertEquals(2, objects.size()); assertEquals(0, receipts.count());
    }

    @Test void invalidRequestIdDoesNotWriteAnything() {
        assertThrows(IllegalArgumentException.class, () -> service.upload(1L, null, file(), "1-1-1-1-1"));
        assertEquals(0, objects.size()); assertEquals(0, receipts.count());
    }

    @Test void migrationSqlCreatesTheDurableReceiptTable() throws Exception {
        String sql = new ClassPathResource("db/migration/V21__create_direct_upload_receipts.sql").getContentAsString(StandardCharsets.UTF_8);
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:direct_migration;MODE=MySQL", "sa", ""); var statement = connection.createStatement()) {
            statement.execute(sql);
            var rows = statement.executeQuery("SELECT COUNT(*) FROM direct_upload_receipt"); assertTrue(rows.next()); assertEquals(0, rows.getInt(1));
        }
    }

    @Test void migrationSqlMatchesHibernateAndSupportsReplay() throws Exception {
        jdbc.execute("DROP TABLE direct_upload_receipt");
        jdbc.execute(new ClassPathResource("db/migration/V21__create_direct_upload_receipts.sql").getContentAsString(StandardCharsets.UTF_8));
        entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getSchemaManager().validateMappedObjects();
        String id = id(); var first = service.upload(1L, null, file(), id);
        assertEquals(first.id(), service.upload(1L, null, file(), id).id()); assertEquals(1, writes.get());
    }
}
