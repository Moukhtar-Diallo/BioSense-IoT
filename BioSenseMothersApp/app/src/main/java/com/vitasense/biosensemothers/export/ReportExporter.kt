package com.vitasense.biosensemothers.export

import android.content.Context
import android.graphics.Bitmap
import com.itextpdf.kernel.colors.ColorConstants
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.layout.Document
import com.itextpdf.layout.element.Cell
import com.itextpdf.layout.element.Image
import com.itextpdf.layout.element.Paragraph
import com.itextpdf.layout.element.Table
import com.itextpdf.layout.properties.TextAlignment
import com.itextpdf.layout.properties.UnitValue
import com.itextpdf.io.image.ImageDataFactory
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.Patient
import com.vitasense.biosensemothers.model.RiskLevel
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Génère un rapport PDF par patiente : en-tête, tableau des mesures des
// dernières 24h, graphique de tendances, saisies manuelles, score MEOWS
// moyen et recommandation automatique.
object ReportExporter {

    private val timeFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    fun exportPatientReport(
        context: Context,
        patient: Patient,
        measurements: List<Measurement>,
        chartBitmap: Bitmap?
    ): File? {
        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val file = File(reportsDir, "rapport_${patient.name.replace(" ", "_")}_${System.currentTimeMillis()}.pdf")

            val writer = PdfWriter(file)
            val pdfDoc = PdfDocument(writer)
            val document = Document(pdfDoc)

            addHeader(document, patient)
            addMeasurementsTable(document, measurements)
            chartBitmap?.let { addChartImage(document, it) }
            addManualEntries(document, measurements)
            addMeowsSummary(document, measurements)

            document.close()
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun addHeader(document: Document, patient: Patient) {
        document.add(
            Paragraph("VitaSense Technologies — BioSense for Mothers")
                .setBold().setFontSize(16f)
        )
        document.add(Paragraph("Rapport de suivi obstétrical").setFontSize(12f))
        document.add(Paragraph("Généré le ${timeFormat.format(Date())}").setFontSize(10f))
        document.add(Paragraph(" "))
        document.add(
            Paragraph("Patiente : ${patient.name}").setBold()
        )
        document.add(
            Paragraph(
                "Âge gestationnel : ${patient.gestationalWeekAge} SA · DPA : ${patient.dueDate} · " +
                    "G${patient.gravidity}P${patient.parity} · Groupe sanguin : ${patient.bloodType}"
            )
        )
        document.add(Paragraph(" "))
    }

    private fun addMeasurementsTable(document: Document, measurements: List<Measurement>) {
        document.add(Paragraph("Mesures des dernières 24h").setBold().setFontSize(13f))

        val table = Table(UnitValue.createPercentArray(floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f)))
            .useAllAvailableWidth()

        listOf("Heure", "BPM", "SpO2", "T°C", "FR", "HRV", "MEOWS", "TA", "Démo").forEach {
            table.addHeaderCell(Cell().add(Paragraph(it).setBold()))
        }

        measurements.sortedBy { it.timestamp }.forEach { m ->
            table.addCell(timeFormat.format(Date(m.timestamp)))
            table.addCell(m.bpm.toString())
            table.addCell("${m.spo2}%")
            table.addCell(m.temperature.toString())
            table.addCell(m.respiratoryRate.toString())
            table.addCell(m.hrv.toString())
            table.addCell(m.meowsScore.toString())
            table.addCell(
                if (m.bloodPressureSystolic != null && m.bloodPressureDiastolic != null)
                    "${m.bloodPressureSystolic}/${m.bloodPressureDiastolic}"
                else "—"
            )
            table.addCell(if (m.isDemo) "OUI" else "—")
        }

        document.add(table)
        document.add(Paragraph(" "))
    }

    private fun addChartImage(document: Document, bitmap: Bitmap) {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        val imageData = ImageDataFactory.create(stream.toByteArray())
        document.add(Paragraph("Tendances (BPM / SpO2 / Température)").setBold().setFontSize(13f))
        document.add(Image(imageData).setWidth(UnitValue.createPercentValue(100f)))
        document.add(Paragraph(" "))
    }

    private fun addManualEntries(document: Document, measurements: List<Measurement>) {
        val manualEntries = measurements.filter {
            it.bloodPressureSystolic != null || it.bloodGlucose != null || it.weight != null ||
                it.hasEdema != null || it.fetalMovements != null || it.hemoglobin != null ||
                !it.notes.isNullOrBlank()
        }
        if (manualEntries.isEmpty()) return

        document.add(Paragraph("Saisies manuelles").setBold().setFontSize(13f))
        manualEntries.sortedBy { it.timestamp }.forEach { m ->
            val parts = mutableListOf<String>()
            if (m.bloodPressureSystolic != null && m.bloodPressureDiastolic != null) {
                parts += "TA ${m.bloodPressureSystolic}/${m.bloodPressureDiastolic} mmHg"
            }
            m.bloodGlucose?.let { parts += "Glycémie $it mmol/L" }
            m.weight?.let { parts += "Poids $it kg" }
            m.hasEdema?.let { parts += "Œdèmes: ${if (it) "oui" else "non"}" }
            m.fetalMovements?.let { parts += "MAF $it" }
            m.hemoglobin?.let { parts += "Hb $it g/dL" }
            m.notes?.takeIf { it.isNotBlank() }?.let { parts += "Notes: $it" }

            document.add(
                Paragraph("${timeFormat.format(Date(m.timestamp))} — ${parts.joinToString(" · ")}")
                    .setFontSize(10f)
            )
        }
        document.add(Paragraph(" "))
    }

    private fun addMeowsSummary(document: Document, measurements: List<Measurement>) {
        if (measurements.isEmpty()) return

        val avgMeows = measurements.map { it.meowsScore }.average()
        val dominantRisk = measurements
            .groupingBy { it.riskLevel }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: RiskLevel.GREEN.label

        document.add(Paragraph("Synthèse").setBold().setFontSize(13f))
        document.add(Paragraph("Score MEOWS moyen : ${"%.1f".format(avgMeows)}"))
        document.add(
            Paragraph("Niveau de risque dominant : ${dominantRisk.uppercase()}")
                .setFontColor(colorForRisk(dominantRisk))
                .setBold()
        )
        document.add(Paragraph(" "))
        document.add(Paragraph("Recommandation").setBold().setFontSize(13f))
        document.add(Paragraph(recommendationFor(dominantRisk)))
        document.add(Paragraph(" "))
        document.add(
            Paragraph("Score éducatif — ne remplace pas un avis médical professionnel.")
                .setFontSize(9f)
                .setTextAlignment(TextAlignment.CENTER)
        )
    }

    private fun colorForRisk(risk: String) = when (risk) {
        RiskLevel.RED.label -> ColorConstants.RED
        RiskLevel.ORANGE.label -> ColorConstants.ORANGE
        else -> ColorConstants.GREEN
    }

    private fun recommendationFor(risk: String): String = when (risk) {
        RiskLevel.RED.label ->
            "Référer immédiatement la patiente vers une structure de santé équipée. " +
                "Surveillance continue recommandée jusqu'au transfert."
        RiskLevel.ORANGE.label ->
            "Surveiller de près l'évolution des constantes. Renouveler les mesures fréquemment " +
                "et référer en cas d'aggravation."
        else ->
            "Poursuivre la surveillance normale selon le calendrier de suivi prénatal habituel."
    }
}
