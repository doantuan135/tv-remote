package vn.giadinh.tvremote.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

// Protobuf toi thieu cho giao thuc Android TV: chi can so nguyen (varint) va chuoi byte.

private const val VARINT = 0
private const val FIXED64 = 1
private const val BYTES = 2
private const val FIXED32 = 5

/** Goi lon nhat chap nhan tu tivi, tranh thiet bi la bat ta cap phat qua nhieu bo nho. */
private const val MAX_FRAME = 64 * 1024

private fun OutputStream.writeVarint(value: Long) {
    var rest = value
    while (rest and 0x7FL.inv() != 0L) {
        write((rest.toInt() and 0x7F) or 0x80)
        rest = rest ushr 7
    }
    write(rest.toInt())
}

/** Doc mot varint; null neu dong ket thuc dung ranh gioi goi. */
private fun InputStream.readVarint(): Long? {
    var result = 0L
    for (shift in 0 until 64 step 7) {
        val byte = read()
        if (byte < 0) {
            if (shift == 0) return null
            throw EOFException("Goi tin bi cut")
        }
        result = result or ((byte and 0x7F).toLong() shl shift)
        if (byte and 0x80 == 0) return result
    }
    throw IOException("So qua dai")
}

private fun InputStream.readExactly(size: Int): ByteArray {
    val data = ByteArray(size)
    var done = 0
    while (done < size) {
        val read = read(data, done, size - done)
        if (read < 0) throw EOFException("Goi tin bi cut")
        done += read
    }
    return data
}

/** Moi goi tren day co do dai dang varint di truoc. */
internal fun InputStream.readFrame(): ByteArray? {
    val size = readVarint() ?: return null
    if (size !in 0..MAX_FRAME.toLong()) throw IOException("Tivi gui goi tin qua lon")
    return readExactly(size.toInt())
}

internal fun OutputStream.writeFrame(data: ByteArray) {
    val frame = ByteArrayOutputStream(data.size + 5)
    frame.writeVarint(data.size.toLong())
    frame.write(data)
    write(frame.toByteArray())
    flush()
}

internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(field: Int, value: Int) {
        out.writeVarint((field shl 3 or VARINT).toLong())
        out.writeVarint(value.toLong())
    }

    fun bytes(field: Int, value: ByteArray) {
        out.writeVarint((field shl 3 or BYTES).toLong())
        out.writeVarint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String) = bytes(field, value.encodeToByteArray())

    fun message(field: Int, build: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Ban doc cua mot goi protobuf; truong khong biet duoc bo qua. */
internal class ProtoMessage private constructor(private val numbers: Map<Int, Long>, private val blobs: Map<Int, ByteArray>) {
    fun int(field: Int): Int = numbers[field]?.toInt() ?: 0
    fun bytes(field: Int): ByteArray? = blobs[field]
    fun string(field: Int): String = blobs[field]?.decodeToString().orEmpty()
    fun message(field: Int): ProtoMessage? = blobs[field]?.let(::parse)

    companion object {
        fun parse(data: ByteArray): ProtoMessage {
            val numbers = mutableMapOf<Int, Long>()
            val blobs = mutableMapOf<Int, ByteArray>()
            val input = data.inputStream()
            while (true) {
                val tag = input.readVarint() ?: break
                val field = (tag ushr 3).toInt()
                when ((tag and 7).toInt()) {
                    VARINT -> numbers[field] = input.readVarint() ?: throw EOFException("Goi tin bi cut")
                    BYTES -> {
                        val size = input.readVarint() ?: throw EOFException("Goi tin bi cut")
                        if (size !in 0..input.available().toLong()) throw IOException("Goi tin sai do dai")
                        blobs[field] = input.readExactly(size.toInt())
                    }
                    FIXED64 -> input.readExactly(8)
                    FIXED32 -> input.readExactly(4)
                    else -> throw IOException("Goi tin khong doc duoc")
                }
            }
            return ProtoMessage(numbers, blobs)
        }
    }
}
