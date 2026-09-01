package com.vitasense.biosensemothers.demo

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object DemoScenarioDialog {
    fun show(context: Context, onSelected: (DemoScenario) -> Unit) {
        val scenarios = DemoScenario.entries.toTypedArray()
        val titles = scenarios.map { it.title }.toTypedArray()

        MaterialAlertDialogBuilder(context)
            .setTitle("Mode Démo — AFYAFEST 2026")
            .setItems(titles) { _, index -> onSelected(scenarios[index]) }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
