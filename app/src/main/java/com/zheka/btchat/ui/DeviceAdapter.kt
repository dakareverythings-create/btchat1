package com.zheka.btchat.ui

import android.bluetooth.BluetoothDevice
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.zheka.btchat.databinding.ItemDeviceBinding

data class DiscoveredDevice(
    val name: String,
    val address: String,
    val bluetoothDevice: BluetoothDevice
)

private val DEVICE_DIFF = object : DiffUtil.ItemCallback<DiscoveredDevice>() {
    override fun areItemsTheSame(oldItem: DiscoveredDevice, newItem: DiscoveredDevice): Boolean =
        oldItem.address == newItem.address

    override fun areContentsTheSame(oldItem: DiscoveredDevice, newItem: DiscoveredDevice): Boolean =
        oldItem == newItem
}

class DeviceAdapter(
    private val onClick: (DiscoveredDevice) -> Unit
) : ListAdapter<DiscoveredDevice, DeviceAdapter.Holder>(DEVICE_DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDeviceBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.binding.textName.text = item.name
        holder.binding.textAddress.text = item.address
        holder.binding.root.setOnClickListener { onClick(item) }
    }

    class Holder(val binding: ItemDeviceBinding) : RecyclerView.ViewHolder(binding.root)
}
