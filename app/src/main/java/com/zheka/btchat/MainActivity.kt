package com.zheka.btchat

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.zheka.btchat.bt.BluetoothChatManager
import com.zheka.btchat.databinding.ActivityMainBinding
import com.zheka.btchat.ui.DeviceAdapter
import com.zheka.btchat.ui.DiscoveredDevice

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var deviceAdapter: DeviceAdapter
    private var bluetooth: BluetoothAdapter? = null

    private val devices = LinkedHashMap<String, DiscoveredDevice>()

    private var receiverRegistered = false
    private var pendingAction: (() -> Unit)? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val action = pendingAction
            pendingAction = null
            if (grants.values.all { it }) {
                updateStatus()
                action?.invoke()
            } else {
                showStatus("Без разрешений Bluetooth не работает. Нажмите кнопку ещё раз и разрешите доступ.")
            }
        }

    private val enableLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val action = pendingAction
            pendingAction = null
            if (bluetooth?.isEnabled == true) {
                updateStatus()
                action?.invoke()
            } else {
                showStatus("Bluetooth выключен. Включите его и попробуйте снова.")
            }
        }

    private val discoverableLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            BluetoothChatManager.startServer(nickname())
            openChat()
        }

    private val discoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    device?.let { addDevice(it) }
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    binding.progress.visibility = View.VISIBLE
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    binding.progress.visibility = View.GONE
                    if (deviceAdapter.itemCount == 0) {
                        showStatus(
                            "Ничего не найдено. Проверьте, что на втором телефоне включён Bluetooth " +
                                "и видимость. На Android 11 и ниже нужна ещё и включённая геолокация."
                        )
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        bluetooth = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: BluetoothAdapter.getDefaultAdapter()

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedName = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: defaultName()
        binding.inputName.setText(savedName)
        binding.inputName.doAfterTextChanged {
            prefs.edit().putString(KEY_NAME, it?.toString().orEmpty()).apply()
        }

        deviceAdapter = DeviceAdapter { device -> confirmConnect(device) }
        binding.listDevices.layoutManager = LinearLayoutManager(this)
        binding.listDevices.adapter = deviceAdapter

        binding.btnHost.setOnClickListener { ensureReady { startHosting() } }
        binding.btnScan.setOnClickListener { ensureReady { startDiscovery() } }

        if (bluetooth == null) {
            binding.btnHost.isEnabled = false
            binding.btnScan.isEnabled = false
            showStatus("На этом телефоне нет Bluetooth.")
        }
    }

    override fun onStart() {
        super.onStart()
        val adapter = bluetooth ?: return
        if (!hasPermissions()) {
            showStatus("Нажмите «Найти друзей» или «Создать чат» — приложение попросит доступ к Bluetooth.")
            return
        }
        registerDiscoveryReceiver()
        loadBonded(adapter)
        updateStatus()
    }

    override fun onStop() {
        super.onStop()
        if (receiverRegistered) {
            unregisterReceiver(discoveryReceiver)
            receiverRegistered = false
        }
        runCatching { bluetooth?.cancelDiscovery() }
    }

    private fun ensureReady(action: () -> Unit) {
        val adapter = bluetooth ?: return
        if (!hasPermissions()) {
            pendingAction = { ensureReady(action) }
            permissionLauncher.launch(requiredPermissions())
            return
        }
        if (!adapter.isEnabled) {
            pendingAction = { ensureReady(action) }
            runCatching {
                enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }.onFailure {
                pendingAction = null
                showStatus("Не удалось включить Bluetooth. Включите его вручную.")
            }
            return
        }
        action()
    }

    private fun startHosting() {
        showStatus("Делаю телефон видимым для других на 5 минут…")
        runCatching {
            discoverableLauncher.launch(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            )
        }.onFailure {
            BluetoothChatManager.startServer(nickname())
            openChat()
        }
    }

    private fun startDiscovery() {
        val adapter = bluetooth ?: return
        runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
        val started = runCatching { adapter.startDiscovery() }.getOrDefault(false)
        if (!started) {
            showStatus("Не удалось начать поиск. Проверьте, что Bluetooth включён.")
            return
        }
        showStatus("Ищу устройства… На втором телефоне включите Bluetooth и видимость.")
    }

    private fun confirmConnect(device: DiscoveredDevice) {
        MaterialAlertDialogBuilder(this)
            .setTitle(device.name)
            .setMessage(
                "Подключиться к этому телефону? Если устройства ещё не сопряжены, " +
                    "на обоих появится запрос на сопряжение — подтвердите его."
            )
            .setPositiveButton("Подключиться") { _, _ ->
                BluetoothChatManager.connect(device.bluetoothDevice, nickname())
                openChat()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun openChat() {
        startActivity(Intent(this, ChatActivity::class.java))
    }

    private fun registerDiscoveryReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        ContextCompat.registerReceiver(this, discoveryReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun loadBonded(adapter: BluetoothAdapter) {
        runCatching {
            adapter.bondedDevices.forEach { addDevice(it) }
        }
    }

    private fun addDevice(device: BluetoothDevice) {
        val address = device.address ?: return
        val name = runCatching { device.name }.getOrNull()
        if (name.isNullOrBlank() && devices.containsKey(address)) return
        val label = name?.takeIf { it.isNotBlank() } ?: "Без имени"
        devices[address] = DiscoveredDevice(label, address, device)
        deviceAdapter.submitList(devices.values.toList())
    }

    private fun updateStatus() {
        val adapter = bluetooth ?: return
        if (!hasPermissions()) return
        if (!adapter.isEnabled) {
            showStatus("Bluetooth выключен. Включите его, чтобы искать друзей.")
            return
        }
        val myName = runCatching { adapter.name }.getOrNull()
        showStatus(
            if (myName.isNullOrBlank()) {
                "Bluetooth готов."
            } else {
                "Bluetooth готов. Этот телефон виден как «$myName»."
            }
        )
    }

    private fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )

        else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private fun nickname(): String =
        binding.inputName.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: defaultName()

    private fun defaultName(): String = Build.MODEL?.takeIf { it.isNotBlank() }?.take(20) ?: "Друг"

    private fun showStatus(text: String) {
        binding.textStatus.text = text
    }

    companion object {
        private const val PREFS = "btchat"
        private const val KEY_NAME = "name"
    }
}
