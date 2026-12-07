package com.example.medimind

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.example.medimind.data.DateTimes
import com.example.medimind.data.MediMindDatabase
import java.io.File
import java.io.FileOutputStream

object ReportExporter {
    suspend fun create(
        context: Context,
        database: MediMindDatabase,
        fromDate: String,
        toDate: String,
        memberId: Long
    ): File {
        require(fromDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) &&
            toDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && fromDate <= toDate) {
            "Enter a valid date range."
        }

        val fromMillis = DateTimes.parseDateMillis(fromDate)
        val toMillis = DateTimes.parseDateMillis(toDate, endOfDay = true)
        val medicines = database.medicines().all().filter { it.memberId == memberId }.associateBy { it.id }
        val doses = database.doses().between(fromDate, toDate).filter { medicines.containsKey(it.medicineId) }
        val health = database.healthEntries().all(memberId).filter { it.recordedAt in fromMillis..toMillis }
        val symptoms = database.symptoms().all(memberId).filter { it.recordedAt in fromMillis..toMillis }

        val taken = doses.count { it.status == "TAKEN" }
        val completed = doses.count { it.status != "PENDING" }
        val adherence = if (completed == 0) "Not available" else "${(taken * 100.0 / completed).toInt()}%"

        val lines = mutableListOf<String>()
        lines += "MEDIMIND - DOCTOR VISIT REPORT"
        lines += "Report period: $fromDate to $toDate"
        lines += "Generated on: ${DateTimes.today()}"
        lines += ""
        lines += "MEDICINE ADHERENCE"
        lines += "Taken: $taken    Recorded doses: $completed    Adherence: $adherence"
        if (doses.isEmpty()) lines += "No scheduled dose records in this period."
        doses.forEach { item ->
            val medicine = medicines[item.medicineId]
            lines += "${item.scheduledDate} ${item.scheduledTime} - ${medicine?.name ?: "Medicine"} (${medicine?.dose ?: ""}): ${item.status}"
        }
        lines += ""
        lines += "HEALTH JOURNAL"
        if (health.isEmpty()) lines += "No measurements recorded in this period."
        health.forEach { entry ->
            val value = if (entry.type == "BP") {
                "${entry.value1.toInt()}/${(entry.value2 ?: 0.0).toInt()} ${entry.unit}"
            } else {
                "${entry.value1} ${entry.unit}"
            }
            lines += "${DateTimes.dateAt(entry.recordedAt)} - ${entry.type}: $value"
            if (entry.context.isNotBlank()) lines += "  Context: ${entry.context}"
            if (entry.notes.isNotBlank()) lines += "  Notes: ${entry.notes}"
        }
        lines += ""
        lines += "SYMPTOM NOTES"
        if (symptoms.isEmpty()) lines += "No symptom notes recorded in this period."
        symptoms.forEach { entry ->
            lines += "${DateTimes.dateAt(entry.recordedAt)} - ${entry.symptoms}"
            if (entry.notes.isNotBlank()) lines += "  Notes: ${entry.notes}"
        }
        lines += ""
        lines += "This report is a record of user-entered information, not a diagnosis."

        val pdf = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 10f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(15, 120, 100)
            textSize = 16f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }

        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
        var canvas = page.canvas
        var y = 48f
        canvas.drawText(lines.first(), 40f, y, titlePaint)
        y += 30f

        fun startNewPage() {
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
            canvas = page.canvas
            y = 48f
        }

        lines.drop(1).forEach { original ->
            val chunks = if (original.length <= 92) listOf(original) else original.chunked(92)
            chunks.forEach { line ->
                if (y > 790f) startNewPage()
                val isHeader = line == "MEDICINE ADHERENCE" || line == "HEALTH JOURNAL" || line == "SYMPTOM NOTES"
                if (isHeader) {
                    y += 8f
                    paint.textSize = 12f
                    paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
                } else {
                    paint.textSize = 10f
                    paint.typeface = android.graphics.Typeface.DEFAULT
                }
                canvas.drawText(line, 40f, y, paint)
                y += if (isHeader) 20f else 15f
            }
        }
        pdf.finishPage(page)

        val folder = File(context.filesDir, "reports").apply { mkdirs() }
        val output = File(folder, "medimind-report-${System.currentTimeMillis()}.pdf")
        FileOutputStream(output).use { pdf.writeTo(it) }
        pdf.close()
        return output
    }
}
