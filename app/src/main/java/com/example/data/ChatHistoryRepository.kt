package com.example.data

import android.content.Context
import com.example.R
import com.example.model.ChatConversation
import com.example.model.ChatMessage
import com.example.model.MessageRole
import com.example.model.StoredChatMessage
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

class ChatHistoryRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing chat history.")

    fun observeConversations(userId: String): Flow<List<ChatConversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/conversations"
        emitAll(
            db.collection("users").document(userId).collection("conversations")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatConversation::class.java,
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

    suspend fun loadMessages(userId: String, conversationId: String): Result<List<ChatMessage>> {
        val path = "users/$userId/conversations/$conversationId/messages"
        return try {
            require(userId.isNotBlank() && conversationId.isNotBlank())
            val snapshot = db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
                .collection("messages")
                .get()
                .await()

            val stored = snapshot.toObjects(
                StoredChatMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedBy { it.createdAt?.toDate()?.time ?: 0L }

            val messages = stored.map { item ->
                ChatMessage(
                    id = item.id,
                    role = MessageRole.fromWireName(item.role),
                    content = item.content,
                    timestampMillis = item.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                    isStreaming = false,
                    isVoiceOrigin = item.isVoiceOrigin,
                    hasImageAttachment = item.hasImageAttachment,
                    modeId = item.modeId
                )
            }
            Result.success(messages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createConversation(
        title: String,
        preview: String,
        modeId: String
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations"
        return try {
            val uid = requireUserId()
            val convRef = db.collection("users").document(uid).collection("conversations").document()
            docPath = convRef.path
            val cleanTitle = title.trim().take(120).ifBlank { "New conversation" }
            val cleanPreview = preview.trim().take(240)
            val cleanMode = modeId.trim().take(40).ifBlank { "personal" }

            convRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to cleanTitle,
                    "lastMessagePreview" to cleanPreview,
                    "modeId" to cleanMode,
                    "messageCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(convRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendMessage(
        conversationId: String,
        role: MessageRole,
        content: String,
        modeId: String,
        isVoiceOrigin: Boolean,
        hasImageAttachment: Boolean,
        newMessageCount: Int,
        updatedTitle: String? = null
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val cleanContent = content.trim().take(20000)
            require(cleanContent.isNotEmpty()) { "Message content must not be empty" }
            val cleanMode = modeId.trim().take(40).ifBlank { "personal" }

            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            docPath = msgRef.path

            val msgPayload = mapOf(
                "userId" to uid,
                "role" to role.name,
                "content" to cleanContent,
                "modeId" to cleanMode,
                "isVoiceOrigin" to isVoiceOrigin,
                "hasImageAttachment" to hasImageAttachment,
                "createdAt" to FieldValue.serverTimestamp()
            )
            msgRef.set(msgPayload).await()

            val convUpdate = mutableMapOf<String, Any>(
                "lastMessagePreview" to cleanContent.replace("\n", " ").take(240),
                "modeId" to cleanMode,
                "messageCount" to newMessageCount.coerceIn(0, 5000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!updatedTitle.isNullOrBlank()) {
                convUpdate["title"] = updatedTitle.trim().take(120)
            }
            convRef.update(convUpdate).await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(conversationId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            require(conversationId.isNotBlank())
            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            docPath = convRef.path

            val messagesSnap = convRef.collection("messages").get().await()
            val batch = db.batch()
            messagesSnap.documents.forEach { batch.delete(it.reference) }
            batch.delete(convRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
