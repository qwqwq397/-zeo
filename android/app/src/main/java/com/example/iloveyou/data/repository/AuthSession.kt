package com.example.iloveyou.data.repository

import java.io.IOException
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

// Deliberately not a data class: no credential-bearing toString in crash reports.
internal class Credentials(
    val access: String,
    val refresh: String?,
    val userId: Long?,
    val requestId: String? = null
)

/**
 * Identity is stable throughout rotation. Both coroutine IO requests and the
 * blocking MediaDataSource use this same gate. Never hold the gate during HTTP.
 */
class AuthSession internal constructor(
    private val gate: Any,
    initial: Credentials,
    saved: Boolean,
    private val persist: (Credentials) -> Boolean,
    private val renew: (Credentials) -> Credentials,
    private val erase: () -> Unit
) {
    val userId: Long? = initial.userId
    @Volatile var sessionActive = true
        private set
    @Volatile var persistent = saved
        private set
    private var expired = false
    private var credentials: Credentials? = initial
    private var flight: FutureTask<Credentials>? = null

    private fun current(): Credentials = synchronized(gate) {
        if (expired) throw ApiError(401)
        if (!sessionActive) throw IOException("登录状态已更改")
        credentials ?: throw IOException("登录状态已更改")
    }

    internal fun close() = synchronized(gate) {
        sessionActive = false
        persistent = false
    }

    internal fun takeRevocation(): Credentials? = synchronized(gate) {
        val grant = credentials
        credentials = null
        grant
    }

    /** One replay, and only after a server 401. Never replay timeouts or 5xx. */
    internal fun <T> authorized(call: (String) -> T): T {
        val initial = current()
        var access = initial.access
        try {
            // Finish an interrupted refresh before trying the old access token.
            val sent = if (initial.requestId != null) refresh(initial.access) else initial
            access = sent.access
            val result = try {
                call(access)
            } catch (e: ApiError) {
                if (e.status != 401 || sent.refresh == null) throw e
                access = refresh(sent.access).access
                call(access)
            }
            current() // Do not publish a previous account's late response.
            return result
        } catch (e: ApiError) {
            if (e.status == 401) synchronized(gate) {
                if (current().access != access) throw IOException("登录状态刚有更新，请重试")
                expired = true
                close()
                credentials = null
                erase()
            }
            throw e
        }
    }

    private fun refresh(rejected: String): Credentials {
        val task = synchronized(gate) {
            val latest = current()
            if (latest.access != rejected) return latest
            flight ?: FutureTask { rotate() }.also { flight = it }
        }
        // FutureTask.run has a single winner. Other callers join its result,
        // including transport errors, instead of issuing parallel refreshes.
        task.run()
        try {
            task.get()
            return current()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("请求中断，请重试", e)
        } finally {
            synchronized(gate) { if (task.isDone && flight === task) flight = null }
        }
    }

    private fun rotate(): Credentials {
        val pending = synchronized(gate) {
            val old = current()
            if (old.refresh == null) throw ApiError(401)
            if (old.requestId != null) old else {
                val next = Credentials(old.access, old.refresh, userId, UUID.randomUUID().toString())
                if (persistent && !persist(next)) throw IOException("暂时无法安全保存登录状态，请稍后重试")
                credentials = next
                next
            }
        }
        val next = renew(pending)
        if (next.userId != userId || next.refresh == null) throw ApiError(502)
        return synchronized(gate) {
            current()
            // If final storage fails, the previous durable (refresh, requestId)
            // pair still recovers the server result. Keep using it on retry.
            if (persistent && !persist(next)) throw IOException("暂时无法安全保存登录状态，请稍后重试")
            credentials = next
            next
        }
    }
}
