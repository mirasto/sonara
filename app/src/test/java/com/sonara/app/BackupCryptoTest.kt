package com.sonara.app

import com.sonara.app.logic.BackupCrypto
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class BackupCryptoTest {
    private val password = "їжак і йод 42".toCharArray()
    private val block = 64 * 1024
    private val header = 35

    private fun seal(data: ByteArray) = ByteArrayOutputStream().also { out ->
        BackupCrypto.encrypt(out, password).use { it.write(data) }
    }.toByteArray()
    private fun open(file: ByteArray, key: CharArray = password) = BackupCrypto.decrypt(file.inputStream(), key).use { it.readBytes() }
    private fun rejects(file: ByteArray, key: CharArray = password) {
        assertThrows(IOException::class.java) { open(file, key) }
    }

    @Test fun roundTripAtBlockEdges() {
        for (size in listOf(0, 1, block - 1, block, block + 1, block * 2, block * 2 + 5)) {
            val data = ByteArray(size) { (it * 31).toByte() }
            assertArrayEquals("$size", data, open(seal(data)))
        }
    }

    @Test fun acceptsDecomposedLetters() {
        val decomposed = java.text.Normalizer.normalize(String(password), java.text.Normalizer.Form.NFD).toCharArray()
        assertFalse(password.contentEquals(decomposed))
        assertEquals("text", String(open(seal("text".toByteArray()), decomposed)))
    }

    @Test fun hidesContentAndUsesFreshSalt() {
        val data = "secret code 1234".toByteArray()
        val first = seal(data)
        assertFalse(String(first, Charsets.ISO_8859_1).contains("secret"))
        assertFalse(first.contentEquals(seal(data)))
    }

    @Test fun rejectsWrongPasswordAndChanges() {
        val file = seal(ByteArray(block * 2 + 100) { it.toByte() })
        rejects(file, "wrong password".toCharArray())
        // Salt, nonce prefix, first block, last tag.
        for (at in listOf(12, 30, header + 5, file.size - 1)) {
            rejects(file.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() })
        }
        val sealed = block + 16
        rejects(file.copyOf(file.size - 1))
        rejects(file.copyOf(header + sealed))
        rejects(file.copyOf(header))
        rejects(file.copyOf(10))
        rejects(file + 0)
        val swapped = file.copyOf()
        file.copyInto(swapped, header, header + sealed, header + sealed * 2)
        file.copyInto(swapped, header + sealed, header, header + sealed)
        rejects(swapped)
    }

    @Test fun rejectsExcessiveWork() {
        val file = seal(ByteArray(1))
        java.nio.ByteBuffer.wrap(file).putInt(8, Int.MAX_VALUE)
        rejects(file)
    }

    @Test fun recognizesProtectedFiles() {
        assertTrue(BackupCrypto.isProtected(seal(ByteArray(0)).inputStream()))
        assertFalse(BackupCrypto.isProtected("{\"app\":\"sonara\"}".byteInputStream()))
        assertFalse(BackupCrypto.isProtected("SON".byteInputStream()))
    }
}
