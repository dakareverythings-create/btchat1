package com.zheka.btchat.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Waiting : ConnectionState
    data object Connecting : ConnectionState
    data class Connected(val peer: String) : ConnectionState
    data class Failed(val reason: String) : ConnectionState
}

data class ChatMessage(
    val text: String,
    val fromMe: Boolean,
    val time: Long = System.currentTimeMillis()
)

/**
 * Держит единственное Bluetooth-соединение на всё приложение.
 * Живёт дольше Activity, поэтому история переживает поворот экрана.
 */
object BluetoothChatManager {

    private const val SERVICE_NAME = "BTChat"
    private val SERVICE_UUID: UUID = UUID.fromString("8ce255c0-223a-11e0-ac64-0803450c9a66")

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val writeLock = Any()

    /** Номер «сессии». Старые потоки не могут перезаписать состояние новой. */
    @Volatile
    private var generation = 0

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var output: DataOutputStream? = null

    @Volatile
    var myName: String = "Я"

    val adapter: BluetoothAdapter?
        get() = BluetoothAdapter.getDefaultAdapter()

    @SuppressLint("MissingPermission")
    fun startServer(name: String) {
        val bluetooth = adapter
        if (bluetooth == null) {
            _state.value = ConnectionState.Failed("На этом телефоне нет Bluetooth.")
            return
        }

        val gen = reset()
        myName = name
        _state.value = ConnectionState.Waiting

        Thread({
            try {
                val server = bluetooth.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                serverSocket = server
                val client = server.accept()
                closeServer()
                if (gen == generation) {
                    openSocket(gen, client)
                } else {
                    runCatching { client.close() }
                }
            } catch (e: Exception) {
                closeServer()
                post(gen, ConnectionState.Failed(describe("Не удалось начать приём", e)))
            }
        }, "bt-server").start()
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, name: String) {
        val gen = reset()
        myName = name
        _state.value = ConnectionState.Connecting

        Thread({
            var client: BluetoothSocket? = null
            try {
                runCatching { adapter?.cancelDiscovery() }
                client = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                client.connect()
                if (gen == generation) {
                    openSocket(gen, client)
                } else {
                    runCatching { client.close() }
                }
            } catch (e: Exception) {
                runCatching { client?.close() }
                post(gen, ConnectionState.Failed(describe("Не удалось подключиться", e)))
            }
        }, "bt-connect").start()
    }

    fun sendText(text: String) {
        if (_state.value !is ConnectionState.Connected) return
        val gen = generation
        try {
            val stream = output ?: throw IOException("Нет соединения")
            Frame.write(stream, Frame.TEXT, text.toByteArray(Charsets.UTF_8), writeLock)
            addMessage(gen, ChatMessage(text, fromMe = true))
        } catch (e: Exception) {
            post(gen, ConnectionState.Failed(describe("Не удалось отправить", e)))
        }
    }

    fun disconnect() {
        generation++
        closeServer()
        closeSocket()
        _state.value = ConnectionState.Idle
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(gen: Int, client: BluetoothSocket) {
        socket = client
        val out = DataOutputStream(client.outputStream)
        val input = DataInputStream(client.inputStream)
        output = out

        post(gen, ConnectionState.Connected(peerLabel(client)))

        try {
            Frame.write(out, Frame.HELLO, myName.toByteArray(Charsets.UTF_8), writeLock)
        } catch (e: Exception) {
            post(gen, ConnectionState.Failed(describe("Ошибка соединения", e)))
            closeSocket()
            return
        }

        try {
            while (gen == generation) {
                val frame = Frame.read(input) ?: break
                when (frame.first) {
                    Frame.HELLO -> {
                        val peer = String(frame.second, Charsets.UTF_8).trim()
                        if (peer.isNotEmpty()) {
                            post(gen, ConnectionState.Connected(peer))
                        }
                    }
                    Frame.TEXT -> {
                        addMessage(gen, ChatMessage(String(frame.second, Charsets.UTF_8), fromMe = false))
                    }
                }
            }
            post(gen, ConnectionState.Failed("Собеседник отключился."))
        } catch (e: Exception) {
            post(gen, ConnectionState.Failed(describe("Связь прервана", e)))
        } finally {
            if (gen == generation) {
                closeSocket()
                closeServer()
            }
        }
    }

    private fun reset(): Int {
        val gen = ++generation
        closeServer()
        closeSocket()
        _messages.value = emptyList()
        return gen
    }

    private fun post(gen: Int, newState: ConnectionState) {
        if (gen == generation) {
            _state.value = newState
        }
    }

    private fun addMessage(gen: Int, message: ChatMessage) {
        if (gen != generation) return
        _messages.update { it + message }
    }

    private fun closeSocket() {
        output = null
        val current = socket
        socket = null
        runCatching { current?.close() }
    }

    private fun closeServer() {
        val current = serverSocket
        serverSocket = null
        runCatching { current?.close() }
    }

    @SuppressLint("MissingPermission")
    private fun peerLabel(client: BluetoothSocket): String {
        val device = client.remoteDevice
        val name = runCatching { device.name }.getOrNull()
        return if (name.isNullOrBlank()) device.address else name
    }

    private fun describe(prefix: String, error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        return "$prefix: $detail"
    }
}
