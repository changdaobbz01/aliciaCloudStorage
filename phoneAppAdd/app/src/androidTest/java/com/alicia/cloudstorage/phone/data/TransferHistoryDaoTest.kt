package com.alicia.cloudstorage.phone.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransferHistoryDaoTest {
    private lateinit var database: TransferHistoryDatabase
    private lateinit var dao: TransferHistoryDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TransferHistoryDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = database.transferHistoryDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun recordsAreScopedAndPruned() = runBlocking {
        dao.upsert(entity("account-a", 1L, 1L))
        dao.upsertAndPrune(entity("account-a", 2L, 2L), limit = 1)
        dao.upsert(entity("account-b", 3L, 3L))

        assertEquals(listOf(2L), dao.load("account-a", 10).map { it.taskId })
        assertEquals(listOf(3L), dao.load("account-b", 10).map { it.taskId })
    }

    @Test
    fun replaceScopeDoesNotTouchAnotherAccount() = runBlocking {
        dao.upsert(entity("account-a", 1L, 1L))
        dao.upsert(entity("account-b", 2L, 2L))
        dao.replaceScope("account-a", listOf(entity("account-a", 3L, 3L)))

        assertEquals(listOf(3L), dao.load("account-a", 10).map { it.taskId })
        assertEquals(listOf(2L), dao.load("account-b", 10).map { it.taskId })
    }

    @Test
    fun migrationPreservesHistoryForBothAccounts() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "transfer-migration-${System.nanoTime()}.db"
        val old = context.openOrCreateDatabase(name, 0, null)
        old.execSQL("""CREATE TABLE transfer_history (`scope_key` TEXT NOT NULL, `task_id` INTEGER NOT NULL, `kind` TEXT NOT NULL, `item_kind` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `source_node_ids` TEXT NOT NULL, `source_uri` TEXT, `destination_uri` TEXT, `transferred_bytes` INTEGER NOT NULL, `total_bytes` INTEGER, `progress_percent` INTEGER, `location_label` TEXT, `error_message` TEXT, `created_at_millis` INTEGER NOT NULL, PRIMARY KEY(`scope_key`, `task_id`))""")
        old.execSQL("CREATE INDEX index_transfer_history_scope_key_created_at_millis ON transfer_history(scope_key, created_at_millis)")
        for (account in listOf("account-a", "account-b")) {
            old.execSQL("INSERT INTO transfer_history VALUES (?, 1, 'DOWNLOAD', 'FILE', 'original.bin', 'COMPLETED', '[7]', NULL, NULL, 123, 123, 100, NULL, NULL, 77)", arrayOf(account))
        }
        old.version = 1
        old.close()
        val upgraded = Room.databaseBuilder(context, TransferHistoryDatabase::class.java, name)
            .addMigrations(TransferHistoryDatabase.MIGRATION_1_2).build()
        try {
            for (account in listOf("account-a", "account-b")) {
                val rows = upgraded.transferHistoryDao().load(account, 10)
                assertEquals(1, rows.size)
                assertEquals("original.bin", rows.single().title)
                assertEquals(123L, rows.single().transferredBytes)
                assertEquals(null, rows.single().uploadRecoveryJson)
            }
            val recovery = """{"parentId":17,"checkpoint":{"attemptId":"d225b39f-235d-452e-b168-072d74588a3a"}}"""
            upgraded.transferHistoryDao().upsert(entity("account-a", 2, 99).copy(uploadRecoveryJson = recovery))
            assertEquals(recovery, upgraded.transferHistoryDao().load("account-a", 10).first().uploadRecoveryJson)
            assertEquals(1, upgraded.transferHistoryDao().load("account-b", 10).size)
        } finally { upgraded.close(); context.deleteDatabase(name) }
    }

    private fun entity(scope: String, taskId: Long, createdAt: Long): TransferHistoryEntity =
        TransferHistoryEntity(
            scopeKey = scope,
            taskId = taskId,
            kind = "DOWNLOAD",
            itemKind = "FILE",
            title = "file-$taskId",
            status = "COMPLETED",
            sourceNodeIds = listOf(taskId),
            sourceUri = null,
            destinationUri = null,
            transferredBytes = 10L,
            totalBytes = 10L,
            progressPercent = 100,
            locationLabel = null,
            errorMessage = null,
            createdAtMillis = createdAt,
        )
}
