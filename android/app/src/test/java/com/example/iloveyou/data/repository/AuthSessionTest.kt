package com.example.iloveyou.data.repository

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class AuthSessionTest {
    private val old = Credentials("old-access", "old-refresh", 7L)
    private val fresh = Credentials("new-access", "new-refresh", 7L)

    private class Disk(var saved: Credentials?) {
        var erased = 0
        var writable = true

        fun open(renew: (Credentials) -> Credentials): AuthSession = AuthSession(
            Any(), requireNotNull(saved), true, {
                if (writable) saved = it
                writable
            }, renew, {
                saved = null
                erased++
            }
        )
    }

    @Test fun parallelUnauthorizedCallsRotateExactlyOnce() {
        val disk = Disk(old)
        val refreshes = AtomicInteger()
        val attempts = AtomicInteger()
        val session = disk.open {
            refreshes.incrementAndGet()
            assertEquals(4, UUID.fromString(it.requestId).version())
            assertSame(it, disk.saved)
            fresh
        }
        val pool = Executors.newFixedThreadPool(8)
        val arrived = CountDownLatch(8)
        try {
            val jobs = List(8) {
                pool.submit<String> {
                    session.authorized { access ->
                        attempts.incrementAndGet()
                        if (access == old.access) {
                            arrived.countDown()
                            check(arrived.await(5, TimeUnit.SECONDS))
                            throw ApiError(401)
                        }
                        access
                    }
                }
            }
            for (job in jobs) assertEquals(fresh.access, job.get(8, TimeUnit.SECONDS))
            assertEquals(16, attempts.get())
            assertEquals(1, refreshes.get())
            assertSame(fresh, disk.saved)
            assertTrue(session.persistent)
        } finally { pool.shutdownNow() }
    }

    @Test fun interruptedRotationRestoresTheSameIdAndNeverReplaysAnUncertainPost() {
        val disk = Disk(old)
        var sent: String? = null
        val session = disk.open {
            sent = it.requestId
            throw SocketTimeoutException()
        }
        val lost = runCatching { session.authorized<Unit> { throw ApiError(401) } }.exceptionOrNull()
        assertTrue(lost is SocketTimeoutException)
        assertTrue(session.sessionActive)
        assertNotNull(sent)
        assertEquals(sent, disk.saved?.requestId)
        val afterRestart = disk.open {
            assertEquals(sent, it.requestId)
            assertEquals(old.refresh, it.refresh)
            fresh
        }
        var attempts = 0
        val result = runCatching {
            afterRestart.authorized<Unit> {
                assertEquals(fresh.access, it)
                attempts++
                throw SocketTimeoutException()
            }
        }
        assertTrue(result.exceptionOrNull() is SocketTimeoutException)
        assertEquals(1, attempts)
        assertSame(fresh, disk.saved)
        assertNull(disk.saved?.requestId)
        assertTrue(afterRestart.sessionActive)
    }

    @Test fun logoutDuringRefreshPreservesRevocationAndRejectsLateCredential() {
        val disk = Disk(old)
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val session = disk.open {
            started.countDown()
            check(finish.await(5, TimeUnit.SECONDS))
            fresh
        }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val call = pool.submit<Boolean> {
                runCatching {
                    session.authorized { if (it == old.access) throw ApiError(401) }
                }.exceptionOrNull() is IOException
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            session.close()
            val revocation = requireNotNull(session.takeRevocation())
            assertEquals(old.refresh, revocation.refresh)
            assertNotNull(revocation.requestId)
            val other = Credentials("next", "other", 22L)
            disk.saved = other
            finish.countDown()
            assertTrue(call.get(5, TimeUnit.SECONDS))
            assertSame(other, disk.saved)
            assertEquals(0, disk.erased)
            assertFalse(session.sessionActive)
        } finally {
            finish.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun hardExpiryAndDemoNeverLoop() {
        for (demo in listOf(true, false)) {
            val disk = Disk(if (demo) Credentials("demo", null, 3L) else old)
            var attempts = 0
            var rotations = 0
            val session = disk.open { rotations++; fresh }
            val result = runCatching {
                session.authorized<Unit> { attempts++; throw ApiError(401) }
            }
            assertEquals(401, (result.exceptionOrNull() as ApiError).status)
            assertEquals(if (demo) 1 else 2, attempts)
            assertEquals(if (demo) 0 else 1, rotations)
            assertEquals(1, disk.erased)
            assertFalse(session.sessionActive)
            assertNull(disk.saved)
        }
    }

    @Test fun staleResultsCannotAffectTheNextLogin() {
        val disk = Disk(old)
        val session = disk.open { error("must not refresh") }
        val result = runCatching {
            session.authorized {
                session.close()
                "private response"
            }
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(0, disk.erased)
    }

    @Test fun failedPreflightDoesNotSpendARefreshAndWrongUserNeverReplacesOwner() {
        val disk = Disk(old)
        disk.writable = false
        var network = 0
        val session = disk.open { network++; Credentials("wrong", "another", 8L) }
        val blocked = runCatching { session.authorized<Unit> { throw ApiError(401) } }
        assertTrue(blocked.exceptionOrNull() is IOException)
        assertSame(old, disk.saved)
        assertTrue(session.sessionActive)
        assertEquals(0, network)
        disk.writable = true
        val incorrect = runCatching { session.authorized<Unit> { throw ApiError(401) } }
        assertEquals(502, (incorrect.exceptionOrNull() as ApiError).status)
        assertEquals(1, network)
        assertEquals(7L, requireNotNull(disk.saved?.userId))
        assertEquals(old.refresh, disk.saved?.refresh)
        assertTrue(session.sessionActive)
    }
}
