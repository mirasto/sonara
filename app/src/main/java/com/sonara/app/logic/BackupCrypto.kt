package com.sonara.app.logic

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for backup files.
 *
 * Header: magic, PBKDF2 iterations, salt, nonce prefix. The body is a list of AES-256-GCM blocks.
 * Every block authenticates the header, its position and whether it is the last one,
 * so changed, reordered or cut files are rejected.
 */
object BackupCrypto {
    const val MIN_PASSWORD = 8
    private const val ITERATIONS = 600_000
    private const val BLOCK = 64 * 1024
    private const val TAG = 16
    private const val SALT = 16
    private const val PREFIX = 7
    private val MAGIC = "SONARAE1".toByteArray(Charsets.US_ASCII)
    private val HEADER = MAGIC.size + 4 + SALT + PREFIX

    /** Consumes the beginning of [input]. */
    fun isProtected(input: InputStream): Boolean {
        val start = ByteArray(MAGIC.size)
        return input.readBlock(start) == start.size && start.contentEquals(MAGIC)
    }

    /** Closing the result writes the final block and closes [out]. */
    fun encrypt(out: OutputStream, password: CharArray): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val prefix = ByteArray(PREFIX).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).putInt(ITERATIONS).put(salt).put(prefix).array()
        val key = deriveKey(password, salt, ITERATIONS)
        out.write(header)
        return Encryptor(out, key, header, prefix)
    }

    /** Throws [IOException] if the password is wrong or the file is damaged, at the latest at its end. */
    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val header = ByteArray(HEADER)
        if (input.readBlock(header) != HEADER) throw IOException("Short header")
        val buffer = ByteBuffer.wrap(header)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        val iterations = buffer.int
        // The limit keeps a crafted file from blocking the app.
        if (!magic.contentEquals(MAGIC) || iterations !in 100_000..5_000_000) throw IOException("Unsupported file")
        val salt = ByteArray(SALT).also(buffer::get)
        val prefix = ByteArray(PREFIX).also(buffer::get)
        return Decryptor(input, deriveKey(password, salt, iterations), header, prefix)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        // Keyboards can enter the same letter as one or two characters.
        val text = Normalizer.normalize(java.nio.CharBuffer.wrap(password), Normalizer.Form.NFC).toCharArray()
        val spec = PBEKeySpec(text, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
            text.fill('\u0000')
        }
    }

    private fun cipher(mode: Int, key: SecretKey, header: ByteArray, prefix: ByteArray, index: Int, last: Boolean): Cipher {
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(index).put(if (last) 1 else 0).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG * 8, nonce))
            updateAAD(header)
        }
    }

    /** Reads until [target] is full or the stream ends. */
    private fun InputStream.readBlock(target: ByteArray): Int {
        var size = 0
        while (size < target.size) {
            val n = read(target, size, target.size - size)
            if (n < 0) break
            size += n
        }
        return size
    }

    private class Encryptor(private val out: OutputStream, private val key: SecretKey, private val header: ByteArray,
                            private val prefix: ByteArray) : OutputStream() {
        private val block = ByteArray(BLOCK)
        private var size = 0
        private var index = 0
        private var closed = false

        private fun flushBlock(last: Boolean) {
            out.write(cipher(Cipher.ENCRYPT_MODE, key, header, prefix, index, last).doFinal(block, 0, size))
            index = Math.incrementExact(index)
            size = 0
        }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            while (from < off + len) {
                // A full block is kept until more data arrives, because it may be the last one.
                if (size == BLOCK) flushBlock(last = false)
                val n = minOf(BLOCK - size, off + len - from)
                b.copyInto(block, size, from, from + n)
                size += n
                from += n
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            out.use { flushBlock(last = true) }
        }
    }

    private class Decryptor(private val input: InputStream, private val key: SecretKey, private val header: ByteArray,
                            private val prefix: ByteArray) : InputStream() {
        private var sealed = ByteArray(BLOCK + TAG)
        private var ahead = ByteArray(BLOCK + TAG)
        private var sealedSize = input.readBlock(sealed)
        private var plain = ByteArray(0)
        private var position = 0
        private var index = 0
        private var finished = false

        private fun nextBlock() {
            val aheadSize = if (sealedSize == sealed.size) input.readBlock(ahead) else 0
            val last = aheadSize == 0
            if (sealedSize < TAG) throw IOException("Damaged file")
            plain = try {
                cipher(Cipher.DECRYPT_MODE, key, header, prefix, index, last).doFinal(sealed, 0, sealedSize)
            } catch (e: java.security.GeneralSecurityException) {
                throw IOException("Wrong password or damaged file", e)
            }
            position = 0
            index = Math.incrementExact(index)
            finished = last
            sealed = ahead.also { ahead = sealed }
            sealedSize = aheadSize
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == plain.size) {
                if (finished) return -1
                nextBlock()
            }
            val n = minOf(len, plain.size - position)
            plain.copyInto(b, off, position, position + n)
            position += n
            return n
        }

        override fun close() = input.close()
    }
}
