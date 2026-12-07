package com.example.medimind

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.core.content.FileProvider
import com.example.medimind.data.DateTimes
import com.example.medimind.data.DoseHistoryEntity
import com.example.medimind.data.FamilyMemberEntity
import com.example.medimind.data.HealthEntryEntity
import com.example.medimind.data.MediMindDatabase
import com.example.medimind.data.MedicineEntity
import com.example.medimind.data.PrescriptionEntity
import com.example.medimind.data.SymptomEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * WebView bridge. All health records are stored locally in Room.
 * The legacy JSON method remains available so older pages can continue to synchronize.
 */
class Bridge(context: Context) {
    private val ctx = context.applicationContext
    private val db = MediMindDatabase.get(ctx)

    @JavascriptInterface
    fun openHospitalSearch(category: String): Boolean {
        val query = when (category.lowercase()) {
            "hospital" -> "hospitals near me"
            "clinic" -> "clinics near me"
            "urgent" -> "urgent care hospitals near me"
            else -> return false
        }
        return try {
            val url = Uri.parse(
                "https://www.google.com/maps/search/?api=1&query=" + Uri.encode(query)
            )
            val intent = Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun bootstrap(legacyJson: String): String = runBlocking(Dispatchers.IO) {
        val memberDao = db.familyMembers()
        if (memberDao.all().isEmpty()) {
            memberDao.insert(FamilyMemberEntity(name = "Me", relationship = "Self"))
        }
        val defaultMember = memberDao.all().firstOrNull()?.id ?: 1L

        val legacy = try { JSONArray(legacyJson) } catch (_: Exception) { JSONArray() }
        if (db.medicines().all().isEmpty()) {
            for (index in 0 until legacy.length()) {
                val item = legacy.optJSONObject(index) ?: continue
                val id = item.optLong("id", System.currentTimeMillis() + index)
                val name = item.optString("name", "").trim()
                if (name.isEmpty()) continue
                val dose = item.optString("dose", "")
                val time = item.optString("time", "09:00")
                db.medicines().upsert(MedicineEntity(id, name, dose, time, defaultMember))
            }
        } else {
            // Import medicines created in the old UI after Room became available,
            // without replacing their existing history.
            for (index in 0 until legacy.length()) {
                val item = legacy.optJSONObject(index) ?: continue
                val id = item.optLong("id", 0L)
                val name = item.optString("name", "").trim()
                if (id <= 0L || name.isEmpty()) continue
                if (db.medicines().all().none { it.id == id }) {
                    db.medicines().upsert(
                        MedicineEntity(
                            id = id,
                            name = name,
                            dose = item.optString("dose", ""),
                            time = item.optString("time", "09:00"),
                            memberId = defaultMember
                        )
                    )
                }
            }
        }

        ensureDoseRows()
        db.doses().markPastPendingMissed(DateTimes.today())
        Scheduler.scheduleAll(ctx, medicinesAsJson(db.medicines().active()).toString())
        stateJson()
    }

    @JavascriptInterface
    fun sync(json: String) {
        runBlocking(Dispatchers.IO) {
            val array = try { JSONArray(json) } catch (_: Exception) { JSONArray() }
            val knownMembers = db.familyMembers().all()
            val defaultMember = knownMembers.firstOrNull()?.id ?: 1L
            val current = db.medicines().all().associateBy { it.id }
            val incomingIds = mutableSetOf<Long>()

            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optLong("id", 0L)
                val name = item.optString("name", "").trim()
                if (id <= 0L || name.isEmpty()) continue
                incomingIds.add(id)
                val existing = current[id]
                val memberId = item.optLong("memberId", existing?.memberId ?: defaultMember)
                val time = item.optString("time", existing?.time ?: "09:00")
                val dose = item.optString("dose", existing?.dose ?: "")
                db.medicines().upsert(
                    MedicineEntity(
                        id = id,
                        name = name,
                        dose = dose,
                        time = time,
                        memberId = memberId,
                        active = true,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                    )
                )
                val status = item.optString("status", "").uppercase()
                if (status in setOf("TAKEN", "MISSED", "SKIPPED", "PENDING")) {
                    db.doses().upsert(
                        DoseHistoryEntity(
                            medicineId = id,
                            scheduledDate = DateTimes.today(),
                            scheduledTime = time,
                            status = status,
                            actualTakenAt = if (status == "TAKEN") System.currentTimeMillis() else null
                        )
                    )
                }
            }

            // A removed medicine is made inactive in future schedules; its historical
            // dose rows remain available for reports.
            current.values.filter { it.id !in incomingIds }.forEach {
                db.medicines().upsert(it.copy(active = false))
            }
            ensureDoseRows()
            Scheduler.scheduleAll(ctx, medicinesAsJson(db.medicines().active()).toString())
        }
    }

    @JavascriptInterface
    fun setDoseStatus(medicineId: String, date: String, time: String, status: String): Boolean =
        runBlocking(Dispatchers.IO) {
            val normalized = status.uppercase()
            if (normalized !in setOf("TAKEN", "MISSED", "SKIPPED", "PENDING")) return@runBlocking false
            val id = medicineId.toLongOrNull() ?: return@runBlocking false
            val medicine = db.medicines().all().firstOrNull { it.id == id } ?: return@runBlocking false
            val scheduledTime = time.ifBlank { medicine.time }
            db.doses().upsert(
                DoseHistoryEntity(
                    medicineId = id,
                    scheduledDate = date,
                    scheduledTime = scheduledTime,
                    status = normalized,
                    actualTakenAt = if (normalized == "TAKEN") System.currentTimeMillis() else null
                )
            )
            if (date == DateTimes.today() && normalized in setOf("TAKEN", "MISSED", "SKIPPED")) {
                val notifications = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notifications.cancel((id % 1000000000L).toInt())
            }
            true
        }

    @JavascriptInterface
    fun doseHistory(fromDate: String, toDate: String): String = runBlocking(Dispatchers.IO) {
        val medicines = db.medicines().all().associateBy { it.id }
        val rows = db.doses().between(fromDate, toDate)
        JSONArray().apply {
            rows.forEach { dose ->
                val medicine = medicines[dose.medicineId]
                put(JSONObject().apply {
                    put("medicineId", dose.medicineId)
                    put("medicineName", medicine?.name ?: "Deleted medicine")
                    put("memberId", medicine?.memberId ?: 1L)
                    put("dose", medicine?.dose ?: "")
                    put("date", dose.scheduledDate)
                    put("time", dose.scheduledTime)
                    put("status", dose.status)
                    put("actualTakenAt", dose.actualTakenAt ?: JSONObject.NULL)
                    put("notes", dose.notes ?: "")
                })
            }
        }.toString()
    }

    @JavascriptInterface
    fun familyMembers(): String = runBlocking(Dispatchers.IO) {
        JSONArray().apply {
            db.familyMembers().all().forEach { member ->
                put(JSONObject().apply {
                    put("id", member.id)
                    put("name", member.name)
                    put("relationship", member.relationship)
                })
            }
        }.toString()
    }

    @JavascriptInterface
    fun addFamilyMember(name: String, relationship: String): String = runBlocking(Dispatchers.IO) {
        val cleanName = name.trim().take(80)
        if (cleanName.isEmpty()) return@runBlocking ""
        val id = db.familyMembers().insert(
            FamilyMemberEntity(name = cleanName, relationship = relationship.trim().take(40).ifBlank { "Family" })
        )
        JSONObject().put("id", id).put("name", cleanName).put("relationship", relationship).toString()
    }

    @JavascriptInterface
    fun addHealthEntry(
        type: String,
        value1: String,
        value2: String,
        unit: String,
        context: String,
        notes: String,
        recordedAt: String,
        memberId: String
    ): Boolean = runBlocking(Dispatchers.IO) {
        val normalized = type.uppercase()
        if (normalized !in setOf("BP", "SUGAR", "WEIGHT")) return@runBlocking false
        val first = value1.toDoubleOrNull() ?: return@runBlocking false
        val second = value2.toDoubleOrNull()
        if (!first.isFinite() || (second != null && !second.isFinite())) return@runBlocking false
        if (normalized == "BP" && (second == null || first !in 40.0..300.0 || second !in 20.0..200.0)) return@runBlocking false
        if (normalized == "SUGAR" && first !in 20.0..1000.0) return@runBlocking false
        if (normalized == "WEIGHT" && first !in 1.0..500.0) return@runBlocking false
        val timestamp = recordedAt.toLongOrNull() ?: System.currentTimeMillis()
        val member = memberId.toLongOrNull() ?: db.familyMembers().all().firstOrNull()?.id ?: 1L
        db.healthEntries().insert(
            HealthEntryEntity(
                memberId = member,
                type = normalized,
                value1 = first,
                value2 = second,
                unit = unit.take(24),
                context = context.take(80),
                notes = notes.take(1000),
                recordedAt = timestamp
            )
        )
        true
    }

    @JavascriptInterface
    fun healthEntries(memberId: String): String = runBlocking(Dispatchers.IO) {
        val member = memberId.toLongOrNull() ?: 0L
        JSONArray().apply {
            db.healthEntries().all(member).forEach { entry ->
                put(JSONObject().apply {
                    put("id", entry.id)
                    put("memberId", entry.memberId)
                    put("type", entry.type)
                    put("value1", entry.value1)
                    put("value2", entry.value2 ?: JSONObject.NULL)
                    put("unit", entry.unit)
                    put("context", entry.context)
                    put("notes", entry.notes)
                    put("recordedAt", entry.recordedAt)
                })
            }
        }.toString()
    }

    @JavascriptInterface
    fun addSymptom(symptoms: String, notes: String, recordedAt: String, memberId: String): Boolean =
        runBlocking(Dispatchers.IO) {
            val clean = symptoms.trim().take(500)
            if (clean.isEmpty()) return@runBlocking false
            val member = memberId.toLongOrNull() ?: db.familyMembers().all().firstOrNull()?.id ?: 1L
            db.symptoms().insert(
                SymptomEntryEntity(
                    memberId = member,
                    symptoms = clean,
                    notes = notes.take(1000),
                    recordedAt = recordedAt.toLongOrNull() ?: System.currentTimeMillis()
                )
            )
            true
        }

    @JavascriptInterface
    fun symptoms(memberId: String): String = runBlocking(Dispatchers.IO) {
        JSONArray().apply {
            db.symptoms().all(memberId.toLongOrNull() ?: 0L).forEach { entry ->
                put(JSONObject().apply {
                    put("id", entry.id)
                    put("memberId", entry.memberId)
                    put("symptoms", entry.symptoms)
                    put("notes", entry.notes)
                    put("recordedAt", entry.recordedAt)
                })
            }
        }.toString()
    }

    @JavascriptInterface
    fun savePrescriptionImage(
        dataUrl: String,
        doctorName: String,
        clinicName: String,
        prescriptionDate: String,
        notes: String,
        memberId: String
    ): String = runBlocking(Dispatchers.IO) {
        val comma = dataUrl.indexOf(',')
        if (comma < 0 || dataUrl.length > 16_000_000) return@runBlocking ""
        val header = dataUrl.substring(0, comma)
        val mime = Regex("data:([^;]+);base64").find(header)?.groupValues?.getOrNull(1) ?: "image/jpeg"
        val extension = when (mime.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val bytes = try { Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT) } catch (_: Exception) {
            return@runBlocking ""
        }
        if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) return@runBlocking ""
        val selectedMember = memberId.toLongOrNull() ?: db.familyMembers().all().firstOrNull()?.id ?: 1L
        val id = db.prescriptions().insert(
            PrescriptionEntity(
                memberId = selectedMember,
                imagePath = "",
                doctorName = doctorName.trim().take(120),
                clinicName = clinicName.trim().take(120),
                prescriptionDate = prescriptionDate.take(10),
                notes = notes.take(1000)
            )
        )
        val folder = File(ctx.filesDir, "prescriptions").apply { mkdirs() }
        val file = File(folder, "prescription_$id.$extension")
        try {
            withContext(Dispatchers.IO) { FileOutputStream(file).use { it.write(bytes) } }
            val current = db.prescriptions().byId(id) ?: return@runBlocking ""
            db.prescriptions().update(current.copy(imagePath = file.absolutePath))
            JSONObject().put("id", id).put("date", prescriptionDate).toString()
        } catch (_: Exception) {
            db.prescriptions().delete(id)
            file.delete()
            ""
        }
    }

    @JavascriptInterface
    fun prescriptions(memberId: String): String = runBlocking(Dispatchers.IO) {
        JSONArray().apply {
            db.prescriptions().all(memberId.toLongOrNull() ?: 0L).forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("memberId", item.memberId)
                    put("doctorName", item.doctorName)
                    put("clinicName", item.clinicName)
                    put("prescriptionDate", item.prescriptionDate)
                    put("notes", item.notes)
                })
            }
        }.toString()
    }

    @JavascriptInterface
    fun prescriptionImage(id: String): String = runBlocking(Dispatchers.IO) {
        val item = db.prescriptions().byId(id.toLongOrNull() ?: return@runBlocking "")
            ?: return@runBlocking ""
        val file = File(item.imagePath)
        if (!file.isFile || file.length() > 12L * 1024L * 1024L) return@runBlocking ""
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        "data:$mime;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }

    @JavascriptInterface
    fun deletePrescription(id: String): Boolean = runBlocking(Dispatchers.IO) {
        val item = db.prescriptions().byId(id.toLongOrNull() ?: return@runBlocking false)
            ?: return@runBlocking false
        if (item.imagePath.isNotBlank()) File(item.imagePath).delete()
        db.prescriptions().delete(item.id)
        true
    }


    @JavascriptInterface
    fun shareDoctorReport(fromDate: String, toDate: String, memberId: String): Boolean = runBlocking(Dispatchers.IO) {
        try {
            val file = ReportExporter.create(ctx, db, fromDate, toDate, memberId.toLongOrNull() ?: 1L)
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share MediMind doctor report").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) { ctx.startActivity(chooser) }
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun ensureDoseRows() {
        val today = DateTimes.today()
        val now = System.currentTimeMillis()
        db.medicines().active().forEach { medicine ->
            val day = java.util.Calendar.getInstance().apply {
                timeInMillis = medicine.createdAt
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            var safety = 0
            while (DateTimes.dateAt(day.timeInMillis) <= today && safety < 3650) {
                val date = DateTimes.dateAt(day.timeInMillis)
                if (db.doses().find(medicine.id, date, medicine.time) == null) {
                    val scheduledAt = DateTimes.todayAt(medicine.time)
                    val isPast = date < today || (date == today && scheduledAt != null && scheduledAt < now)
                    db.doses().upsert(
                        DoseHistoryEntity(
                            medicineId = medicine.id,
                            scheduledDate = date,
                            scheduledTime = medicine.time,
                            status = if (isPast) "MISSED" else "PENDING"
                        )
                    )
                }
                day.add(java.util.Calendar.DAY_OF_YEAR, 1)
                safety++
            }
        }
    }

    private suspend fun stateJson(): String {
        val medicines = db.medicines().active()
        val doses = db.doses().forDate(DateTimes.today()).associateBy { it.medicineId to it.scheduledTime }
        val output = JSONObject()
        output.put("medicines", medicinesAsJson(medicines, doses))
        output.put("members", JSONArray().apply {
            db.familyMembers().all().forEach { member ->
                put(JSONObject().put("id", member.id).put("name", member.name).put("relationship", member.relationship))
            }
        })
        return output.toString()
    }

    private fun medicinesAsJson(
        medicines: List<MedicineEntity>,
        doses: Map<Pair<Long, String>, DoseHistoryEntity> = emptyMap()
    ) = JSONArray().apply {
        medicines.forEach { medicine ->
            val status = doses[medicine.id to medicine.time]?.status ?: "PENDING"
            put(JSONObject().apply {
                put("id", medicine.id)
                put("name", medicine.name)
                put("dose", medicine.dose)
                put("time", medicine.time)
                put("memberId", medicine.memberId)
                put("status", status)
                put("taken", status == "TAKEN")
            })
        }
    }
}
