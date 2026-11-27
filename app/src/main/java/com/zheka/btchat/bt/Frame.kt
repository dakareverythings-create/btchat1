package com.zheka.btchat.bt

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException

/**
 * Кадр протокола: [тип: 1 байт][длина: 4 байта][полезная нагрузка: UTF-8].
 *
 * Длина обязательна, иначе сообщения с переводами строк и любые символы
 * могли бы «разъехаться» при чтении из потока.
 */
internal object Frame {

    const val HELLO = 1
    const val TEXT = 2

    private const val MAX_SIZE = 64 * 1024

    fun write(out: DataOutputStream, type: Int, payload: ByteArray, lock: Any) {
        synchronized(lock) {
            out.writeByte(type)
            out.writeInt(payload.size)
            out.write(payload)
            out.flush()
        }
    }

    /** Возвращает null, если собеседник корректно закрыл соединение. */
    fun read(input: DataInputStream): Pair<Int, ByteArray>? {
        val type = try {
            input.readUnsignedByte()
        } catch (e: EOFException) {
            return null
        }
        val size = try {
            input.readInt()
        } catch (e: EOFException) {
            return null
        }
        if (size < 0 || size > MAX_SIZE) {
            throw IOException("Некорректный размер кадра: $size")
        }
        val payload = ByteArray(size)
        try {
            input.readFully(payload)
        } catch (e: EOFException) {
            return null
        }
        return type to payload
    }
}
