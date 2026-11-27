package com.zheka.btchat

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.zheka.btchat.bt.BluetoothChatManager
import com.zheka.btchat.bt.ConnectionState
import com.zheka.btchat.databinding.ActivityChatBinding
import com.zheka.btchat.ui.MessageAdapter
import kotlinx.coroutines.launch

class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private val messageAdapter = MessageAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.listMessages.layoutManager = LinearLayoutManager(this)
        binding.listMessages.adapter = messageAdapter

        binding.btnSend.setOnClickListener { send() }
        binding.inputMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                send()
                true
            } else {
                false
            }
        }
        binding.btnClose.setOnClickListener {
            BluetoothChatManager.disconnect()
            finish()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    BluetoothChatManager.state.collect { render(it) }
                }
                launch {
                    BluetoothChatManager.messages.collect { messages ->
                        messageAdapter.submitList(messages)
                        if (messages.isNotEmpty()) {
                            binding.listMessages.scrollToPosition(messages.size - 1)
                        }
                    }
                }
            }
        }

        render(BluetoothChatManager.state.value)
    }

    private fun send() {
        val text = binding.inputMessage.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        BluetoothChatManager.sendText(text)
        binding.inputMessage.setText("")
    }

    private fun render(state: ConnectionState) {
        val connected = state is ConnectionState.Connected
        binding.inputMessage.isEnabled = connected
        binding.btnSend.isEnabled = connected

        when (state) {
            is ConnectionState.Connected -> {
                binding.textPeer.text = state.peer
                binding.textStatus.text = "Подключено"
                binding.banner.visibility = View.GONE
            }

            ConnectionState.Waiting -> {
                binding.textPeer.text = "Ожидание друга"
                binding.textStatus.text = "Приём подключений"
                showBanner("Ждём подключения. На втором телефоне нажмите «Найти друзей» и выберите этот телефон в списке.")
            }

            ConnectionState.Connecting -> {
                binding.textPeer.text = "Подключение…"
                binding.textStatus.text = ""
                showBanner("Подключаюсь к телефону. Подтвердите запрос на сопряжение, если он появился.")
            }

            is ConnectionState.Failed -> {
                binding.textStatus.text = "Нет связи"
                showBanner(state.reason + "\n\nНажмите «Закрыть» и попробуйте снова.")
            }

            ConnectionState.Idle -> {
                binding.textPeer.text = "Чат закрыт"
                binding.textStatus.text = ""
                showBanner("Соединение закрыто.")
            }
        }
    }

    private fun showBanner(text: String) {
        binding.banner.text = text
        binding.banner.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            BluetoothChatManager.disconnect()
        }
    }
}
