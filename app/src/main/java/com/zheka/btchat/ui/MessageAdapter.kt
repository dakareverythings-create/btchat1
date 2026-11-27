package com.zheka.btchat.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.zheka.btchat.bt.ChatMessage
import com.zheka.btchat.databinding.ItemMessageMeBinding
import com.zheka.btchat.databinding.ItemMessageThemBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TYPE_ME = 1
private const val TYPE_THEM = 2

private val MESSAGE_DIFF = object : DiffUtil.ItemCallback<ChatMessage>() {
    override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
        oldItem === newItem

    override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean =
        oldItem == newItem
}

class MessageAdapter : ListAdapter<ChatMessage, RecyclerView.ViewHolder>(MESSAGE_DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    override fun getItemViewType(position: Int): Int =
        if (getItem(position).fromMe) TYPE_ME else TYPE_THEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_ME) {
            MeHolder(ItemMessageMeBinding.inflate(inflater, parent, false))
        } else {
            ThemHolder(ItemMessageThemBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = getItem(position)
        val stamp = timeFormat.format(Date(message.time))
        when (holder) {
            is MeHolder -> {
                holder.binding.textMessage.text = message.text
                holder.binding.textTime.text = stamp
            }
            is ThemHolder -> {
                holder.binding.textMessage.text = message.text
                holder.binding.textTime.text = stamp
            }
        }
    }

    class MeHolder(val binding: ItemMessageMeBinding) : RecyclerView.ViewHolder(binding.root)

    class ThemHolder(val binding: ItemMessageThemBinding) : RecyclerView.ViewHolder(binding.root)
}
