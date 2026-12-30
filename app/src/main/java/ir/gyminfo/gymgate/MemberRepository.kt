package ir.gyminfo.gymgate

import kotlin.math.sqrt

data class MemberMatch(val member: MemberEntity, val similarity: Float)

class MemberRepository(private val dao: MemberDao, private val crypto: BiometricCrypto) {
    suspend fun addMember(name: String, embedding: FloatArray) {
        require(name.isNotBlank()) { "Member name is required." }
        require(embedding.size == 256) { "Invalid face embedding." }
        dao.insert(MemberEntity(name = name.trim(), encryptedEmbedding = crypto.encryptEmbedding(embedding)))
    }

    suspend fun getAllMembers(): List<MemberEntity> = dao.getAll()
    suspend fun deleteMember(member: MemberEntity) = dao.delete(member)

    suspend fun findBestMatch(query: FloatArray): MemberMatch? {
        val q = normalize(query)
        var best: MemberMatch? = null
        for (member in dao.getAll()) {
            val stored = try { crypto.decryptEmbedding(member.encryptedEmbedding) } catch (_: Exception) { continue }
            if (stored.size != q.size) continue
            var score = 0f
            for (i in stored.indices) score += stored[i] * q[i]
            if (best == null || score > best.similarity) best = MemberMatch(member, score)
        }
        return best
    }

    private fun normalize(vector: FloatArray): FloatArray {
        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-12f)
        return FloatArray(vector.size) { vector[it] / norm }
    }
}
