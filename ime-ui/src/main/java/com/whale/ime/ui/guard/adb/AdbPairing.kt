// Adapted from Shizuku, Apache-2.0. See assets/licenses/wireless-adb.
package com.whale.ime.ui.guard.adb

import androidx.annotation.Keep
import org.conscrypt.Conscrypt
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket

internal const val LOOPBACK = "127.0.0.1"
private const val IO_TIMEOUT = 3_000
private const val PEER_INFO_SIZE = 8192
private const val SPAKE2 = 0
private const val PEER_INFO = 1

internal fun Socket.connectLocal(port: Int) {
    require(port in 1..65535)
    connect(InetSocketAddress(LOOPBACK, port), IO_TIMEOUT)
    soTimeout = IO_TIMEOUT
    tcpNoDelay = true
}

internal fun AdbIdentity.tlsSocket(socket: Socket, port: Int): SSLSocket =
    (tls.socketFactory.createSocket(socket, LOOPBACK, port, true) as SSLSocket).apply {
        soTimeout = IO_TIMEOUT
        startHandshake()
    }

internal fun pairAdb(port: Int, code: String, identity: AdbIdentity) {
    require(code.length == 6 && code.all { it in '0'..'9' })
    Socket().use { socket ->
        socket.connectLocal(port)
        identity.tlsSocket(socket, port).use { tls ->
            val exported = checkNotNull(Conscrypt.exportKeyingMaterial(tls, "adb-label\u0000", null, 64))
            val password = code.toByteArray(Charsets.US_ASCII) + exported
            exported.fill(0)
            val pairing = try { PairingContext.create(password) } finally { password.fill(0) }
            pairing.use {
                val input = DataInputStream(tls.inputStream)
                val output = DataOutputStream(tls.outputStream)
                output.writePacket(SPAKE2, pairing.message())
                check(pairing.initCipher(input.readPacket(SPAKE2, 32)))
                val peerInfo = ByteArray(PEER_INFO_SIZE)
                identity.adbPublicKey.copyInto(peerInfo, destinationOffset = 1)
                output.writePacket(PEER_INFO, checkNotNull(pairing.encrypt(peerInfo)))
                val deviceInfo = pairing.decrypt(input.readPacket(PEER_INFO, PEER_INFO_SIZE + 16))
                if (deviceInfo?.size != PEER_INFO_SIZE || deviceInfo[0] != 1.toByte()) {
                    throw InvalidAdbPairingCode()
                }
            }
        }
    }
}

internal class InvalidAdbPairingCode : Exception()

private fun DataOutputStream.writePacket(type: Int, data: ByteArray) {
    writeByte(1)
    writeByte(type)
    writeInt(data.size)
    write(data)
    flush()
}

private fun DataInputStream.readPacket(type: Int, size: Int): ByteArray {
    check(readUnsignedByte() == 1 && readUnsignedByte() == type)
    check(readInt() == size)
    return ByteArray(size).also(::readFully)
}

// The native adapter registers these methods against the app's own package.
@Keep
private class PairingContext private constructor(private val handle: Long) : Closeable {
    fun message() = nativeMsg(handle)
    fun initCipher(message: ByteArray) = nativeInitCipher(handle, message)
    fun encrypt(data: ByteArray) = nativeEncrypt(handle, data)
    fun decrypt(data: ByteArray) = nativeDecrypt(handle, data)
    override fun close() = nativeDestroy(handle)

    private external fun nativeMsg(handle: Long): ByteArray
    private external fun nativeInitCipher(handle: Long, message: ByteArray): Boolean
    private external fun nativeEncrypt(handle: Long, data: ByteArray): ByteArray?
    private external fun nativeDecrypt(handle: Long, data: ByteArray): ByteArray?
    private external fun nativeDestroy(handle: Long)

    companion object {
        init { System.loadLibrary("whale_adb_pairing") }

        @JvmStatic
        private external fun nativeConstructor(isClient: Boolean, password: ByteArray): Long

        fun create(password: ByteArray): PairingContext {
            val handle = nativeConstructor(true, password)
            check(handle != 0L)
            return PairingContext(handle)
        }
    }
}
