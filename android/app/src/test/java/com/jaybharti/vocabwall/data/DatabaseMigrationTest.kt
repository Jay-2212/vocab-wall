package com.jaybharti.vocabwall.data

import android.app.Application
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [AppDatabase.MIGRATION_2_3] must create exactly the `impressions` table Room expects (schemas are
 * not exported, so MigrationTestHelper can't be used): drop Room's own table, run the migration,
 * and compare columns and indices with what Room created.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseMigrationTest {

    private lateinit var db: AppDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After fun tearDown() = db.close()

    private fun columns(sql: SupportSQLiteDatabase): List<String> =
        sql.query("PRAGMA table_info(`impressions`)").use { c ->
            buildList {
                while (c.moveToNext()) {
                    // name, type, notnull, dflt_value, pk
                    add("${c.getString(1)}|${c.getString(2)}|${c.getInt(3)}|${c.getString(4)}|${c.getInt(5)}")
                }
            }.sorted()
        }

    private fun indices(sql: SupportSQLiteDatabase): List<String> =
        sql.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'impressions' AND sql IS NOT NULL")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) }.sorted() }

    @Test fun migrationMatchesRoomSchema() {
        val sql = db.openHelper.writableDatabase
        val roomColumns = columns(sql)
        val roomIndices = indices(sql)
        assertEquals(6, roomColumns.size)

        sql.execSQL("DROP TABLE `impressions`")
        AppDatabase.MIGRATION_2_3.migrate(sql)

        assertEquals(roomColumns, columns(sql))
        assertEquals(roomIndices, indices(sql))
        assertEquals(listOf("index_impressions_started_at"), indices(sql))
    }

    @Test fun daoRoundTrip() {
        val dao = db.impressionDao()
        dao.insertOrIgnore(ImpressionEntity("a", itemId = 7, startedAt = 1_000, visibleMs = 500, ended = false))
        dao.grow("a", 3_000, false)
        dao.grow("a", 2_000, true) // visible time never shrinks; ended sticks
        assertEquals(listOf(ImpressionEntity("a", 7, 1_000, 3_000, ended = true)), dao.since(0))
        assertEquals(1, dao.pendingPosts(10).size)
        dao.markPosted("a")
        assertEquals(0, dao.pendingPosts(10).size)
        assertEquals(1, dao.pruneBefore(2_000))
        assertEquals(emptyList<ImpressionEntity>(), dao.since(0))
    }
}
