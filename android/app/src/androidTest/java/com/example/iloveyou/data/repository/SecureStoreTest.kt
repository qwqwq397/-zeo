package com.example.iloveyou.data.repository

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.example.iloveyou.BuildConfig
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SecureStoreTest {
    private val prefs = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("secure_store_only_for_tests", Context.MODE_PRIVATE)
    private val app = object : Application() {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    @Before fun setUp() { prefs.edit().clear().commit() }
    @After fun tearDown() { prefs.edit().clear().commit() }

    @Test fun encryptedAndBoundToEachKey() {
        val store = SecureStore(app)
        val value = "示例草稿，绝不落明文"
        assertTrue(store.write("draft.1", value))
        val first = prefs.getString("draft.1", null)
        assertFalse(requireNotNull(first).contains(value))
        assertEquals(value, SecureStore(app).read("draft.1"))
        assertTrue(store.write("draft.1", value))
        assertNotEquals(first, prefs.getString("draft.1", null))
        prefs.edit().putString("draft.2", first).putString("draft.3", "bad").commit()
        assertNull(store.read("draft.2"))
        assertNull(store.read("draft.3"))
        assertFalse(store.writeIf("draft.1", "stale") { false })
        assertFalse(store.removeIf("draft.1") { false })
        assertEquals(value, store.read("draft.1"))
        assertTrue(store.write("other", value))
        store.removePrefix("draft.")
        assertEquals(setOf("other"), prefs.all.keys)
        assertEquals(value, store.read("other"))
    }

    @Test fun concurrentStoresShareOneKey() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val writes = List(8) { i ->
                pool.submit<Boolean> { SecureStore(app).write("i.$i", "值 $i") }
            }
            writes.forEach { assertTrue(it.get(10, TimeUnit.SECONDS)) }
            repeat(8) { assertEquals("值 $it", SecureStore(app).read("i.$it")) }
        } finally { pool.shutdownNow() }
    }

    @Test fun restoreAndClearNeverContactNetwork() = runBlocking {
        val repository = AccountRepository(app)
        assertFalse(repository.hasSavedSession())
        assertNull(repository.restore())
        val record = JSONObject().put("id", 84L).put("access", "unit-fake-access")
            .put("refresh_token", "unit-fake-refresh")
        val key = "auth.v1@${BuildConfig.API_BASE}"
        assertTrue(SecureStore(app).write(key, record.toString()))
        assertTrue(repository.hasSavedSession())
        assertFalse(prefs.all.values.toString().contains("unit-fake"))
        val session = requireNotNull(repository.restore())
        assertEquals(84L, requireNotNull(session.userId))
        assertTrue(session.persistent)
        assertSame(session, AccountRepository(app).restore())
        repository.clearSession(session)
        assertFalse(session.sessionActive)
        assertFalse(repository.hasSavedSession())
        assertNull(repository.restore())
    }
}
