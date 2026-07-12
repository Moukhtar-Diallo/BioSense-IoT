package com.vitasense.biosensemothers.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.databinding.ItemHistoryRowBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MeasurementHistoryAdapter :
    ListAdapter<Measurement, MeasurementHistoryAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    inner class ViewHolder(val binding: ItemHistoryRowBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, position: Int): ViewHolder {
        val binding = ItemHistoryRowBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val m = getItem(position)
        holder.binding.textTime.text = timeFormat.format(Date(m.timestamp))
        val demoTag = if (m.isDemo) "[DÉMO] " else ""
        holder.binding.textDetails.text =
            "$demoTag" +
                "BPM ${m.bpm} · SpO2 ${m.spo2}% · ${m.temperature}°C · FR ${m.respiratoryRate} · " +
                "HRV ${m.hrv} · MEOWS ${m.meowsScore}"
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Measurement>() {
            override fun areItemsTheSame(a: Measurement, b: Measurement) = a.id == b.id
            override fun areContentsTheSame(a: Measurement, b: Measurement) = a == b
        }
    }
}
