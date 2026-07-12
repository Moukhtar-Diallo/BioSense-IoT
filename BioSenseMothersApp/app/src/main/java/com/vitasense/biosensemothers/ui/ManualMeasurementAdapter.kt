package com.vitasense.biosensemothers.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.databinding.ItemManualRowBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// N'affiche que les mesures contenant au moins une saisie manuelle.
class ManualMeasurementAdapter :
    ListAdapter<Measurement, ManualMeasurementAdapter.ViewHolder>(DIFF) {

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    inner class ViewHolder(val binding: ItemManualRowBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, position: Int): ViewHolder {
        val binding = ItemManualRowBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val m = getItem(position)
        holder.binding.textManualTime.text = dateFormat.format(Date(m.timestamp))

        val parts = mutableListOf<String>()
        if (m.bloodPressureSystolic != null && m.bloodPressureDiastolic != null) {
            parts += "TA ${m.bloodPressureSystolic}/${m.bloodPressureDiastolic}"
        }
        m.bloodGlucose?.let { parts += "Glycémie $it mmol/L" }
        m.weight?.let { parts += "Poids $it kg" }
        m.hasEdema?.let { parts += "Œdèmes: ${if (it) "oui" else "non"}" }
        m.fetalMovements?.let { parts += "MAF $it" }
        m.hemoglobin?.let { parts += "Hb $it g/dL" }
        m.notes?.takeIf { it.isNotBlank() }?.let { parts += "Notes: $it" }

        holder.binding.textManualDetails.text = parts.joinToString(" · ")
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Measurement>() {
            override fun areItemsTheSame(a: Measurement, b: Measurement) = a.id == b.id
            override fun areContentsTheSame(a: Measurement, b: Measurement) = a == b
        }
    }
}
