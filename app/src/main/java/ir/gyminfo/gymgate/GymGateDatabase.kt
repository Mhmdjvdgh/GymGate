package ir.gyminfo.gymgate

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val encryptedEmbedding: ByteArray,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface MemberDao {
    @Insert suspend fun insert(member: MemberEntity): Long
    @Query("SELECT * FROM members ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<MemberEntity>
    @Delete suspend fun delete(member: MemberEntity)
    @Query("SELECT COUNT(*) FROM members") suspend fun count(): Int
}

@Database(entities = [MemberEntity::class], version = 1, exportSchema = false)
abstract class GymGateDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao

    companion object {
        @Volatile private var INSTANCE: GymGateDatabase? = null
        fun getInstance(context: Context): GymGateDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, GymGateDatabase::class.java, "gymgate_members.db"
                ).build().also { INSTANCE = it }
            }
    }
}
