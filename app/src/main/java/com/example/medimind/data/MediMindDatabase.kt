package com.example.medimind.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "family_members")
data class FamilyMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val relationship: String = "Self",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val dose: String,
    val time: String,
    val memberId: Long = 1,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "medicine_schedules",
    foreignKeys = [ForeignKey(
        entity = MedicineEntity::class,
        parentColumns = ["id"],
        childColumns = ["medicineId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index("medicineId"),
        Index(value = ["medicineId", "time"], unique = true)
    ]
)
data class MedicineScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val time: String,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "dose_history",
    primaryKeys = ["medicineId", "scheduledDate", "scheduledTime"],
    foreignKeys = [ForeignKey(
        entity = MedicineEntity::class,
        parentColumns = ["id"],
        childColumns = ["medicineId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("scheduledDate"), Index("medicineId")]
)
data class DoseHistoryEntity(
    val medicineId: Long,
    val scheduledDate: String,
    val scheduledTime: String,
    val status: String = "PENDING",
    val actualTakenAt: Long? = null,
    val notes: String? = null
)

@Entity(tableName = "prescriptions", indices = [Index("memberId"), Index("prescriptionDate")])
data class PrescriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long = 1,
    val imagePath: String,
    val doctorName: String = "",
    val clinicName: String = "",
    val prescriptionDate: String,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "health_entries", indices = [Index("memberId"), Index("recordedAt"), Index("type")])
data class HealthEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long = 1,
    val type: String,
    val value1: Double,
    val value2: Double? = null,
    val unit: String,
    val context: String = "",
    val notes: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "symptom_entries", indices = [Index("memberId"), Index("recordedAt")])
data class SymptomEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long = 1,
    val symptoms: String,
    val notes: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@Dao
interface FamilyMemberDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(member: FamilyMemberEntity): Long

    @Query("SELECT * FROM family_members ORDER BY id")
    suspend fun all(): List<FamilyMemberEntity>

    @Query("SELECT * FROM family_members WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): FamilyMemberEntity?
}

@Dao
interface MedicineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(medicine: MedicineEntity)

    @Query("SELECT * FROM medicines WHERE active = 1 ORDER BY time, name")
    suspend fun active(): List<MedicineEntity>

    @Query("SELECT * FROM medicines ORDER BY time, name")
    suspend fun all(): List<MedicineEntity>

    @Query("DELETE FROM medicines WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface MedicineScheduleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(schedule: MedicineScheduleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(schedule: MedicineScheduleEntity)

    @Query("SELECT * FROM medicine_schedules WHERE medicineId = :medicineId ORDER BY time")
    suspend fun forMedicine(medicineId: Long): List<MedicineScheduleEntity>

    @Query("SELECT * FROM medicine_schedules WHERE enabled = 1 ORDER BY time")
    suspend fun enabled(): List<MedicineScheduleEntity>

    @Query("SELECT * FROM medicine_schedules ORDER BY medicineId, time")
    suspend fun all(): List<MedicineScheduleEntity>

    @Query("DELETE FROM medicine_schedules WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM medicine_schedules WHERE medicineId = :medicineId AND time = :time")
    suspend fun deleteByMedicineAndTime(medicineId: Long, time: String)
}

@Dao
interface DoseHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(dose: DoseHistoryEntity)

    @Query("SELECT * FROM dose_history WHERE scheduledDate = :date ORDER BY scheduledTime")
    suspend fun forDate(date: String): List<DoseHistoryEntity>

    @Query("SELECT * FROM dose_history WHERE scheduledDate BETWEEN :fromDate AND :toDate ORDER BY scheduledDate DESC, scheduledTime")
    suspend fun between(fromDate: String, toDate: String): List<DoseHistoryEntity>

    @Query("SELECT * FROM dose_history WHERE medicineId = :medicineId AND scheduledDate = :date AND scheduledTime = :time LIMIT 1")
    suspend fun find(medicineId: Long, date: String, time: String): DoseHistoryEntity?

    @Query("UPDATE dose_history SET status = 'MISSED' WHERE scheduledDate < :today AND status = 'PENDING'")
    suspend fun markPastPendingMissed(today: String)
}

@Dao
interface PrescriptionDao {
    @Insert
    suspend fun insert(prescription: PrescriptionEntity): Long

    @Update
    suspend fun update(prescription: PrescriptionEntity)

    @Query("SELECT * FROM prescriptions WHERE (:memberId = 0 OR memberId = :memberId) ORDER BY prescriptionDate DESC, createdAt DESC")
    suspend fun all(memberId: Long): List<PrescriptionEntity>

    @Query("SELECT * FROM prescriptions WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): PrescriptionEntity?

    @Query("DELETE FROM prescriptions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface HealthEntryDao {
    @Insert
    suspend fun insert(entry: HealthEntryEntity): Long

    @Query("SELECT * FROM health_entries WHERE (:memberId = 0 OR memberId = :memberId) ORDER BY recordedAt DESC")
    suspend fun all(memberId: Long): List<HealthEntryEntity>

    @Query("SELECT * FROM health_entries WHERE recordedAt BETWEEN :fromMillis AND :toMillis ORDER BY recordedAt")
    suspend fun between(fromMillis: Long, toMillis: Long): List<HealthEntryEntity>

    @Query("DELETE FROM health_entries WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SymptomEntryDao {
    @Insert
    suspend fun insert(entry: SymptomEntryEntity): Long

    @Query("SELECT * FROM symptom_entries WHERE (:memberId = 0 OR memberId = :memberId) ORDER BY recordedAt DESC")
    suspend fun all(memberId: Long): List<SymptomEntryEntity>

    @Query("SELECT * FROM symptom_entries WHERE recordedAt BETWEEN :fromMillis AND :toMillis ORDER BY recordedAt")
    suspend fun between(fromMillis: Long, toMillis: Long): List<SymptomEntryEntity>
}

@Database(
    entities = [
        FamilyMemberEntity::class,
        MedicineEntity::class,
        MedicineScheduleEntity::class,
        DoseHistoryEntity::class,
        PrescriptionEntity::class,
        HealthEntryEntity::class,
        SymptomEntryEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class MediMindDatabase : RoomDatabase() {
    abstract fun familyMembers(): FamilyMemberDao
    abstract fun medicines(): MedicineDao
    abstract fun schedules(): MedicineScheduleDao
    abstract fun doses(): DoseHistoryDao
    abstract fun prescriptions(): PrescriptionDao
    abstract fun healthEntries(): HealthEntryDao
    abstract fun symptoms(): SymptomEntryDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS medicine_schedules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        medicineId INTEGER NOT NULL,
                        time TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(medicineId) REFERENCES medicines(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_medicine_schedules_medicineId ON medicine_schedules(medicineId)"
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_medicine_schedules_medicineId_time ON medicine_schedules(medicineId, time)"
                )
                database.execSQL(
                    """
                    INSERT OR IGNORE INTO medicine_schedules (medicineId, time, enabled, createdAt)
                    SELECT id, time, 1, createdAt FROM medicines WHERE active = 1
                    """.trimIndent()
                )
            }
        }

        @Volatile private var INSTANCE: MediMindDatabase? = null

        fun get(context: Context): MediMindDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MediMindDatabase::class.java,
                    "medimind.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
