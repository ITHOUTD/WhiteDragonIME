// Wire format and TLS upgrade adapted from Shizuku, Apache-2.0.
// See assets/licenses/wireless-adb.
package com.whale.ime.ui.guard.adb

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A single, bounded shell request on this phone's TLS-only adbd endpoint. */
internal fun runAdbRequest(
    port: Int,
    identity: AdbIdentity,
    command: String,
    beforeShell: () -> Boolean = { true },
): String? {
    Socket().use { socket ->
        socket.connectLocal(port)
        val plain = AdbWire(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream))
        plain.send(CONNECT, VERSION, MAX_DATA, "host::")
        check(plain.read().command == START_TLS) { "Expected wireless debugging TLS" }
        plain.send(START_TLS, VERSION, 0)
        identity.tlsSocket(socket, port).use { tls ->
            val wire = AdbWire(DataInputStream(tls.inputStream), DataOutputStream(tls.outputStream))
            check(wire.read().command == CONNECT) { "ADB identity not accepted" }
            if (!beforeShell()) return null
            wire.send(OPEN, LOCAL_ID, 0, "shell:$command")
            val reply = wire.read()
            check(reply.command == OKAY && reply.destination == LOCAL_ID && reply.source != 0)
            val result = ByteArrayOutputStream()
            repeat(MAX_PACKETS) {
                val message = wire.read()
                check(message.source == reply.source && message.destination == LOCAL_ID)
                when (message.command) {
                    WRITE -> {
                        check(result.size() + message.payload.size <= MAX_OUTPUT)
                        result.write(message.payload)
                        wire.send(OKAY, LOCAL_ID, reply.source)
                    }
                    CLOSE -> {
                        wire.send(CLOSE, LOCAL_ID, reply.source)
                        return result.toString(Charsets.UTF_8.name()).trim()
                    }
                    else -> error("Unexpected ADB stream response")
                }
            }
            error("ADB response exceeded packet limit")
        }
    }
}

private data class AdbPacket(
    val command: Int,
    val source: Int,
    val destination: Int,
    val payload: ByteArray,
)

private class AdbWire(private val input: DataInputStream, private val output: DataOutputStream) {
    fun send(command: Int, source: Int, destination: Int, value: String? = null) {
        val payload = value?.let { "$it\u0000".toByteArray() } ?: byteArrayOf()
        val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command)
            .putInt(source)
            .putInt(destination)
            .putInt(payload.size)
            .putInt(payload.checksum())
            .putInt(command.inv())
        output.write(header.array())
        output.write(payload)
        output.flush()
    }

    fun read(): AdbPacket {
        val header = ByteArray(HEADER_BYTES).also(input::readFully)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val source = buffer.int
        val destination = buffer.int
        val size = buffer.int
        val checksum = buffer.int
        check(command == buffer.int.inv() && size in 0..MAX_DATA)
        val payload = ByteArray(size).also(input::readFully)
        check(checksum == payload.checksum())
        return AdbPacket(command, source, destination, payload)
    }

    private fun ByteArray.checksum() = sumOf { it.toInt() and 0xff }
}

private const val CONNECT = 0x4e584e43
private const val START_TLS = 0x534c5453
private const val OPEN = 0x4e45504f
private const val OKAY = 0x59414b4f
private const val WRITE = 0x45545257
private const val CLOSE = 0x45534c43
private const val VERSION = 0x01000000
private const val LOCAL_ID = 1
private const val HEADER_BYTES = 24
private const val MAX_DATA = 4096
private const val MAX_PACKETS = 16
private const val MAX_OUTPUT = 16_384
