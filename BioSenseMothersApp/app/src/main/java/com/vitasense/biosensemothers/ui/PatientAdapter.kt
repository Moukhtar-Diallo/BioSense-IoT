package com.vitasense.biosensemothers.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.vitasense.biosensemothers.R
import com.vitasense.biosensemothers.databinding.ItemPatientCardBinding
import com.vitasense.biosensemothers.model.RiskLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PatientAdapter(
    private val onMeasureClick: (PatientCardUiState) -> Unit,
    private val onDetailClick: (PatientCardUiState) -> Unit
) : ListAdapter<PatientCardUiState, PatientAdapter.ViewHolder>(DIFF) {

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    inner class ViewHolder(val binding: ItemPatientCardBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, position: Int): ViewHolder {
        val binding = ItemPatientCardBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val state = getItem(position)
        val b = holder.binding

        b.textPatientName.text = state.patient.name
        b.textGestationalAge.text = holder.itemView.context.getString(
            R.string.gestational_age_format, state.patient.gestationalWeekAge
        )

        val latest = state.latest
        b.textDemoBadge.visibility = if (latest?.isDemo == true) android.view.View.VISIBLE else android.view.View.GONE

        if (latest != null) {
            b.textBpm.text = "BPM ${latest.bpm} ${state.bpmTrend.arrow}"
            b.textSpo2.text = "SpO2 ${latest.spo2}%"
            b.textTemp.text = "${latest.temperature}°C ${state.tempTrend.arrow}"
            b.textLastMeasureTime.text = holder.itemView.context.getString(
                R.string.last_measure_format, timeFormat.format(Date(latest.timestamp))
            )

            val (badgeText, badgeBg) = when (RiskLevel.entries.find { it.label == latest.riskLevel }) {
                RiskLevel.RED -> "ROUGE" to R.drawable.bg_badge_red
                RiskLevel.ORANGE -> "ORANGE" to R.drawable.bg_badge_orange
                else -> "VERT" to R.drawable.bg_badge_green
            }
            b.textRiskBadge.text = badgeText
            b.textRiskBadge.setBackgroundResource(badgeBg)

            if (latest.riskLevel == RiskLevel.RED.label) {
                startBlinking(b.cardPatient)
            } else {
                b.cardPatient.clearAnimation()
                b.cardPatient.alpha = 1f
            }
        } else {
            b.textBpm.text = "BPM --"
            b.textSpo2.text = "SpO2 --"
            b.textTemp.text = "--°C"
            b.textLastMeasureTime.text = ""
            b.textRiskBadge.text = "—"
            b.textRiskBadge.setBackgroundResource(R.drawable.bg_badge_green)
        }

        b.btnMeasure.setOnClickListener { onMeasureClick(state) }
        b.btnViewDetail.setOnClickListener { onDetailClick(state) }
    }

    private fun startBlinking(view: android.view.View) {
        val blink = android.view.animation.AlphaAnimation(1f, 0.4f).apply {
            duration = 600
            repeatMode = android.view.animation.Animation.REVERSE
            repeatCount = android.view.animation.Animation.INFINITE
        }
        view.startAnimation(blink)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<PatientCardUiState>() {
            override fun areItemsTheSame(a: PatientCardUiState, b: PatientCardUiState) =
                a.patient.id == b.patient.id

            override fun areContentsTheSame(a: PatientCardUiState, b: PatientCardUiState) =
                a == b
        }
    }
}
