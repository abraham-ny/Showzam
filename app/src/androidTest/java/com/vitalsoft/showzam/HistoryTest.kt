package com.vitalsoft.showzam

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.vitalsoft.showzam.core.database.AppDatabase
import com.vitalsoft.showzam.core.database.Discovery
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    @Test fun repeatsDoNotInflateUniqueDiscoveries() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        val dao = db.history()
        fun item(key: String, at: Long) =
            Discovery(0, key, "tt1", null, "MOVIE", null, null, key, null, "", null, at, "wyzie", null, "KE")
        dao.insert(item("a", 1))
        dao.insert(item("a", 2))
        dao.insert(item("b", 3))
        assertEquals(3, dao.all().size)
        assertEquals(listOf("b", "a"), dao.unique().first().map { it.productionKey })
        assertEquals(2, dao.uniqueSince(0))
        db.close()
    }
}
