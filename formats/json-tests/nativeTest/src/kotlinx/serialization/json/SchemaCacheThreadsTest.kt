/*
 * Copyright 2017-2026 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license.
 */

package kotlinx.serialization.json

import kotlinx.serialization.*
import kotlin.native.concurrent.*
import kotlin.test.*

@OptIn(ObsoleteWorkersApi::class)
class SchemaCacheThreadsTest {
    @Serializable
    data class A(@JsonNames("one", "uno") val a: Int)

    @Serializable
    data class B(@JsonNames("two", "due") val b: String, val a: A)

    @Serializable
    data class C(@JsonNames("three", "tre") val c: List<B>)

    // The names of each class are found for the first time by several threads at once.
    @Test
    fun namesAreFoundByAllThreads() {
        val workers = List(8) { Worker.start() }
        try {
            repeat(200) {
                val json = Json { ignoreUnknownKeys = true }
                val results = workers.map { worker ->
                    worker.execute(TransferMode.SAFE, { json }) { json ->
                        val text = """{"x":0,"tre":[{"y":[],"two":"b","a":{"uno":7,"z":{}}},{"due":"d","a":{"a":8}}]}"""
                        List(20) { json.decodeFromString<C>(text) }.distinct()
                    }
                }
                for (result in results) assertEquals(listOf(C(listOf(B("b", A(7)), B("d", A(8))))), result.result)
            }
        } finally {
            workers.forEach { it.requestTermination().result }
        }
    }
}
