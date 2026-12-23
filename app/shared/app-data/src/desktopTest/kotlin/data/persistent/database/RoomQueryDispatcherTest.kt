/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent.database

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RoomQueryDispatcherTest {
    private val dir = Files.createTempDirectory("room-dispatcher")

    /** 写连接丢了以后, 等它的协程取消不掉; 放在单独的 scope 里, 测试本身不会跟着卡住 */
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun cleanup() {
        scope.cancel()
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `waiting for the writer longer than the limit of Room does not lose it`() = runBlocking {
        val database = open(Dispatchers.Default.forRoomQueries(), waitLimit = 100.milliseconds)
        val logged = captureStdErr {
            val end = System.nanoTime() + 3.seconds.inWholeNanoseconds
            val writers = List(20) {
                scope.launch { while (isActive && System.nanoTime() < end) database.useWriterConnection { delay(20) } }
            }
            withTimeoutOrNull(10.seconds) { writers.joinAll() }
        }
        assertFalse("Timed out attempting to acquire" in logged, logged.take(500))

        val write = scope.async { database.useWriterConnection { } }
        assertNotNull(withTimeoutOrNull(5.seconds) { write.await() }, "the writer is gone")
        database.close()
    }

    @Test
    fun `delay still works and can be cancelled`() = runBlocking {
        val dispatcher = Dispatchers.Default.forRoomQueries()
        assertEquals(1, withTimeoutOrNull(5.seconds) { withContext(dispatcher) { delay(20); 1 } })

        val long = scope.launch(dispatcher) { delay(1000.seconds) }
        delay(50)
        long.cancel()
        assertNotNull(withTimeoutOrNull(5.seconds) { long.join() })
    }

    private suspend fun open(dispatcher: CoroutineDispatcher, waitLimit: Duration): AniDatabase {
        val database = Room.databaseBuilder<AniDatabase>(dir.resolve("test.db").toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(dispatcher)
            .build()
        database.useWriterConnection { }
        val pool = assertNotNull(findPool(database, depth = 3))
        // internal var timeout: Duration, 编译成带后缀的 setter, 参数是 Duration 的内部表示 (纳秒 * 2)
        pool.javaClass.methods.first { it.name.startsWith("setTimeout") }.invoke(pool, waitLimit.inWholeNanoseconds shl 1)
        return database
    }

    private fun findPool(from: Any, depth: Int): Any? {
        if (from.javaClass.simpleName == "ConnectionPoolImpl") return from
        if (depth == 0) return null
        return generateSequence<Class<*>>(from.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .filter { it.type.name.startsWith("androidx.room") && it.type != RoomDatabase::class.java }
            .firstNotNullOfOrNull { field ->
                field.isAccessible = true
                field.get(from)?.takeIf { it !== from }?.let { findPool(it, depth - 1) }
            }
    }

    private suspend fun captureStdErr(block: suspend () -> Unit): String {
        val original = System.err
        val captured = ByteArrayOutputStream()
        System.setErr(PrintStream(captured, true))
        try {
            block()
        } finally {
            System.setErr(original)
        }
        return captured.toString()
    }
}
