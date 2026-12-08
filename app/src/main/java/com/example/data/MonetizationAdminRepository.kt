package com.example.data

import android.content.Context
import com.example.core.FirebaseProvider
import com.example.core.safeGetValue
import com.example.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

class MonetizationAdminRepository(private val context: Context) {
    private val auth: FirebaseAuth? get() = FirebaseProvider.authOrNull(context)
    private val rtdb: FirebaseDatabase? get() = FirebaseProvider.rtdbOrNull(context)
    fun currentUid(): String? = auth?.currentUser?.uid

    fun observeGlobalMonetizationEnabled(): Flow<Boolean> {
        val db = rtdb ?: return flowOf(true)
        return callbackFlow {
            val ref = db.getReference("admin_settings/monetization/globalEnabled")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<Boolean>() ?: true)
                }
                override fun onCancelled(error: DatabaseError) { trySend(true) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeMonetizationPrograms(): Flow<List<MonetizationProgram>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("monetization_programs")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.safeGetValue<MonetizationProgram>() })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeMonetizationRules(): Flow<List<MonetizationRule>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("monetization_rules")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val rules = mutableListOf<MonetizationRule>()
                    snapshot.children.forEach { progNode ->
                        progNode.children.forEach { r ->
                            r.safeGetValue<MonetizationRule>()?.let { rules.add(it) }
                        }
                    }
                    trySend(rules)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeCreatorEarnings(uid: String): Flow<List<CreatorEarning>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("creator_earnings/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.safeGetValue<CreatorEarning>() }.sortedByDescending { it.createdAt })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAuditLogs(): Flow<List<AdminAuditLog>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("admin_audit_logs").orderByChild("createdAt").limitToLast(60)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.safeGetValue<AdminAuditLog>() }.sortedByDescending { it.createdAt })
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun setGlobalMonetizationEnabled(enabled: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("admin_settings/monetization/globalEnabled").setValue(enabled).await()
        recordAdminAudit("GLOBAL_MONETIZATION", "admin_settings/monetization", "globalEnabled=$enabled")
    }

    suspend fun saveMonetizationProgram(program: MonetizationProgram): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val id = program.programId.ifBlank { db.getReference("monetization_programs").push().key.orEmpty() }
        val payload = program.copy(programId = id, updatedAt = System.currentTimeMillis())
        db.getReference("monetization_programs/$id").setValue(payload).await()
        recordAdminAudit("SAVE_PROGRAM", id, "${payload.name} (${payload.operator}, enabled=${payload.enabled})")
    }

    suspend fun saveMonetizationRule(rule: MonetizationRule): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        val progId = rule.programId.ifBlank { "default_creator" }
        val ruleId = rule.ruleId.ifBlank { db.getReference("monetization_rules/$progId").push().key.orEmpty() }
        val payload = rule.copy(ruleId = ruleId, programId = progId, updatedAt = System.currentTimeMillis())
        db.getReference("monetization_rules/$progId/$ruleId").setValue(payload).await()
        recordAdminAudit("SAVE_RULE", "$progId/$ruleId", "${payload.title} (${payload.metricKey} ${payload.comparator} ${payload.minValue})")
    }

    suspend fun deleteMonetizationRule(programId: String, ruleId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("monetization_rules/$programId/$ruleId").removeValue().await()
        recordAdminAudit("DELETE_RULE", "$programId/$ruleId", "Removed eligibility rule")
    }

    suspend fun adminToggleCreatorMonetization(targetUid: String, enabled: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("creator_accounts/$targetUid").updateChildren(
            mapOf("uid" to targetUid, "monetizationEnabled" to enabled, "updatedAt" to System.currentTimeMillis())
        ).await()
        recordAdminAudit("CREATOR_MONETIZATION_TOGGLE", targetUid, "monetizationEnabled=$enabled")
    }

    suspend fun adminToggleEntityVerified(collection: String, id: String, verified: Boolean): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase not configured")
        db.getReference("$collection/$id/verified").setValue(verified).await()
        recordAdminAudit("ENTITY_VERIFY", "$collection/$id", "verified=$verified")
    }

    suspend fun recordFeedLoadMetric(loadTimeMs: Long, itemCount: Int, cacheHit: Boolean) {
        val db = rtdb ?: return
        runCatching {
            val ref = db.getReference("feed_metrics").push()
            ref.setValue(
                mapOf(
                    "metricId" to ref.key,
                    "loadTimeMs" to loadTimeMs,
                    "itemCount" to itemCount,
                    "cacheHit" to cacheHit,
                    "timestamp" to System.currentTimeMillis()
                )
            ).await()
        }
    }

    suspend fun recordAdminAudit(action: String, target: String, details: String) {
        val db = rtdb ?: return
        val uid = currentUid() ?: return
        val email = auth?.currentUser?.email.orEmpty()
        runCatching {
            val ref = db.getReference("admin_audit_logs").push()
            ref.setValue(
                AdminAuditLog(
                    logId = ref.key.orEmpty(),
                    adminUid = uid,
                    adminEmail = email,
                    action = action,
                    target = target,
                    details = details,
                    createdAt = System.currentTimeMillis()
                )
            ).await()
        }
    }
}
