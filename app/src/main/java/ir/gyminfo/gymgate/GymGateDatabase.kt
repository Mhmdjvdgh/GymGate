package ir.gyminfo.gymgate

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val encryptedEmbedding: ByteArray,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "attendance_events",
    indices = [Index("memberId"), Index("timestamp")]
)
data class AttendanceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memberId: Long,
    val memberName: String,
    val eventType: String,
    val timestamp: Long,
    val similarity: Float,
    val source: String,
    val synced: Boolean
) {
    companion object {
        const val EVENT_ENTRY = "ENTRY"
        const val EVENT_EXIT = "EXIT"
        const val SOURCE_STANDALONE = "STANDALONE"
        const val SOURCE_WINDOWS = "WINDOWS"
    }
}

@Dao
interface MemberDao {
    @Insert suspend fun insert(member: MemberEntity): Long
    @Query("SELECT * FROM members ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<MemberEntity>
    @Delete suspend fun delete(member: MemberEntity)
    @Query("SELECT COUNT(*) FROM members") suspend fun count(): Int
}

@Dao
interface AttendanceDao {
    @Insert suspend fun insert(event: AttendanceEventEntity): Long
    @Query("SELECT * FROM attendance_events WHERE memberId = :memberId ORDER BY timestamp DESC, id DESC LIMIT 1")
    suspend fun latestForMember(memberId: Long): AttendanceEventEntity?
    @Query("SELECT * FROM attendance_events WHERE id IN (SELECT MAX(id) FROM attendance_events GROUP BY memberId)")
    suspend fun latestForAllMembers(): List<AttendanceEventEntity>
    @Query("SELECT * FROM attendance_events WHERE timestamp >= :since ORDER BY timestamp ASC, id ASC")
    suspend fun since(since: Long): List<AttendanceEventEntity>
    @Query("SELECT * FROM attendance_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<AttendanceEventEntity>
    @Query("SELECT * FROM attendance_events WHERE synced = 0 ORDER BY timestamp ASC, id ASC LIMIT :limit")
    suspend fun unsynced(limit: Int): List<AttendanceEventEntity>
    @Query("UPDATE attendance_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
    @Query("DELETE FROM attendance_events WHERE memberId = :memberId")
    suspend fun deleteForMember(memberId: Long)
}

@Database(
    entities = [MemberEntity::class, AttendanceEventEntity::class],
    version = 2,
    exportSchema = false
)
abstract class GymGateDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun attendanceDao(): AttendanceDao

    companion object {
        @Volatile private var INSTANCE: GymGateDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `attendance_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`memberId` INTEGER NOT NULL, " +
                        "`memberName` TEXT NOT NULL, " +
                        "`eventType` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`similarity` REAL NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`synced` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_attendance_events_memberId` ON `attendance_events` (`memberId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_attendance_events_timestamp` ON `attendance_events` (`timestamp`)")
            }
        }

        fun getInstance(context: Context): GymGateDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, GymGateDatabase::class.java, "gymgate_members.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
