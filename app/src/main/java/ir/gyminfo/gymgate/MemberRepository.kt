package ir.gyminfo.gymgate

import java.util.Calendar
import kotlin.math.sqrt

data class MemberMatch(val member: MemberEntity, val similarity: Float)

sealed class AttendanceOutcome {
    abstract val inside: Boolean
    data class Recorded(val event: AttendanceEventEntity) : AttendanceOutcome() {
        override val inside: Boolean get() = event.eventType == AttendanceEventEntity.EVENT_ENTRY
    }
    data class Blocked(val message: String, override val inside: Boolean) : AttendanceOutcome()
}

data class AttendanceSummary(val entries: Int, val exits: Int, val inside: Int)

class MemberRepository(
    private val memberDao: MemberDao,
    private val attendanceDao: AttendanceDao,
    private val crypto: BiometricCrypto
) {
    suspend fun addMember(name: String, embedding: FloatArray) {
        require(name.isNotBlank()) { "Member name is required." }
        require(embedding.size == 256) { "Invalid face embedding." }
        memberDao.insert(MemberEntity(name = name.trim(), encryptedEmbedding = crypto.encryptEmbedding(embedding)))
    }

    suspend fun getAllMembers(): List<MemberEntity> = memberDao.getAll()

    suspend fun deleteMember(member: MemberEntity) {
        attendanceDao.deleteForMember(member.id)
        memberDao.delete(member)
    }

    suspend fun findBestMatch(query: FloatArray): MemberMatch? {
        val q = normalize(query)
        var best: MemberMatch? = null
        for (member in memberDao.getAll()) {
            val stored = try { crypto.decryptEmbedding(member.encryptedEmbedding) } catch (_: Exception) { continue }
            if (stored.size != q.size) continue
            var score = 0f
            for (i in stored.indices) score += stored[i] * q[i]
            if (best == null || score > best.similarity) best = MemberMatch(member, score)
        }
        return best
    }

    suspend fun recordAttendance(
        member: MemberEntity,
        role: DeviceRole,
        similarity: Float,
        source: String
    ): AttendanceOutcome {
        val latest = attendanceDao.latestForMember(member.id)
        val inside = latest?.eventType == AttendanceEventEntity.EVENT_ENTRY
        val desiredType: String
        when (role) {
            DeviceRole.ENTRY_EXIT -> desiredType = if (inside) AttendanceEventEntity.EVENT_EXIT else AttendanceEventEntity.EVENT_ENTRY
            DeviceRole.ENTRY_ONLY -> {
                if (inside) return AttendanceOutcome.Blocked("همین حالا داخل است و ورود دوباره ثبت نشد.", true)
                desiredType = AttendanceEventEntity.EVENT_ENTRY
            }
            DeviceRole.EXIT_ONLY -> {
                if (!inside) return AttendanceOutcome.Blocked("هنوز وارد باشگاه نشده است؛ ابتدا ورود لازم است.", false)
                desiredType = AttendanceEventEntity.EVENT_EXIT
            }
            DeviceRole.LOCKER -> return AttendanceOutcome.Blocked("نقش رختکن در این نسخه فعال نیست.", inside)
        }
        val event = AttendanceEventEntity(
            memberId = member.id,
            memberName = member.name,
            eventType = desiredType,
            timestamp = System.currentTimeMillis(),
            similarity = similarity,
            source = source,
            synced = source == AttendanceEventEntity.SOURCE_STANDALONE
        )
        val id = attendanceDao.insert(event)
        return AttendanceOutcome.Recorded(event.copy(id = id))
    }

    suspend fun latestStatusByMember(): Map<Long, Boolean> =
        attendanceDao.latestForAllMembers().associate { it.memberId to (it.eventType == AttendanceEventEntity.EVENT_ENTRY) }

    suspend fun todaySummary(): AttendanceSummary {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val events = attendanceDao.since(start)
        val latestByMember = events.groupBy { it.memberId }.mapValues { it.value.last().eventType }
        return AttendanceSummary(
            entries = events.count { it.eventType == AttendanceEventEntity.EVENT_ENTRY },
            exits = events.count { it.eventType == AttendanceEventEntity.EVENT_EXIT },
            inside = latestByMember.values.count { it == AttendanceEventEntity.EVENT_ENTRY }
        )
    }

    suspend fun recentEvents(limit: Int = 60): List<AttendanceEventEntity> = attendanceDao.recent(limit)

    suspend fun pendingSync(limit: Int = 20): List<AttendanceEventEntity> = attendanceDao.unsynced(limit)

    suspend fun markSynced(ids: List<Long>) {
        if (ids.isNotEmpty()) attendanceDao.markSynced(ids)
    }

    private fun normalize(vector: FloatArray): FloatArray {
        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-12f)
        return FloatArray(vector.size) { vector[it] / norm }
    }
}
