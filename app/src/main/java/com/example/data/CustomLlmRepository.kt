package com.example.data

import android.content.Context
import com.example.R
import com.example.model.AiModelPreset
import com.example.model.CustomLlmConfig
import com.example.model.CustomLlmDraft
import com.example.model.LlmOutputStyle
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CustomLlmRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun observeCustomLlms(userId: String): Flow<List<CustomLlmConfig>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/custom_llms"
        emitAll(
            db.collection("users").document(userId).collection("custom_llms")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CustomLlmConfig::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveCustomLlm(draft: CustomLlmDraft): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_llms"
        var operation = OperationType.WRITE
        return try {
            val uid = requireUserId()
            val cleanName = draft.name.trim().take(80)
            val cleanInstructions = draft.systemInstructions.trim().take(4000)
            require(cleanName.isNotEmpty()) { "LLM name cannot be empty" }
            require(cleanInstructions.isNotEmpty()) { "System instructions cannot be empty" }

            val cleanTagline = draft.tagline.trim().take(160)
            val cleanKnowledge = draft.knowledgeData.trim().take(12000)
            val safePreset = AiModelPreset.fromId(draft.modelPreset.id).id
            val safeStyle = LlmOutputStyle.fromWireName(draft.outputStyle.name).name
            val safeTemp = draft.temperature.toDouble().coerceIn(0.0, 1.0)
            val cleanStarters = draft.starterPrompts
                .map { it.trim().take(140) }
                .filter { it.isNotEmpty() }
                .take(6)

            val collection = db.collection("users").document(uid).collection("custom_llms")
            val existingId = draft.id?.takeIf { it.isNotBlank() && !it.startsWith("local_") }
            val docRef = if (existingId != null) collection.document(existingId) else collection.document()
            docPath = docRef.path

            val exists = if (existingId != null) docRef.get().await().exists() else false
            operation = if (exists) OperationType.UPDATE else OperationType.CREATE

            val mutableFields = mapOf(
                "name" to cleanName,
                "tagline" to cleanTagline,
                "systemInstructions" to cleanInstructions,
                "knowledgeData" to cleanKnowledge,
                "modelPresetId" to safePreset,
                "outputStyle" to safeStyle,
                "temperature" to safeTemp,
                "starterPrompts" to cleanStarters,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (exists) {
                docRef.update(mutableFields).await()
            } else {
                val createPayload = mutableFields + mapOf(
                    "userId" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, operation, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCustomLlm(llmId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/custom_llms/$llmId"
        return try {
            val uid = requireUserId()
            require(llmId.isNotBlank()) { "LLM ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("custom_llms").document(llmId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
