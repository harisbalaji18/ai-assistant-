package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.R
import com.example.model.ChatConversation
import com.example.model.ChatMessage
import com.example.model.CitationSource
import com.example.model.MessageRole
import com.example.model.StoredChatMessage
import com.example.model.isSafeHttpUrl
import com.example.model.sortConversationsPinnedFirst
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val MAX_THUMBNAIL_DIM = 360
private const val MAX_THUMBNAIL_BASE64_LEN = 175_000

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
                    sortConversationsPinnedFirst(
                        snapshot.toObjects(
                            ChatConversation::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    )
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

            val messages = withContext(Dispatchers.Default) {
                stored.map { item ->
                    val decodedBitmap = item.imageThumbnailBase64
                        ?.takeIf { it.isNotBlank() }
                        ?.let { decodeThumbnailBitmap(it) }
                    ChatMessage(
                        id = item.id,
                        role = MessageRole.fromWireName(item.role),
                        content = item.content,
                        timestampMillis = item.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                        isStreaming = false,
                        isVoiceOrigin = item.isVoiceOrigin,
                        hasImageAttachment = item.hasImageAttachment,
                        attachedImage = decodedBitmap,
                        hasFileAttachment = !item.attachmentName.isNullOrBlank(),
                        attachmentName = item.attachmentName,
                        citations = item.citations
                            .orEmpty()
                            .filter { isSafeHttpUrl(it.uri) }
                            .take(12),
                        modeId = item.modeId
                    )
                }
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
        modeId: String,
        customLlmId: String? = null
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations"
        return try {
            val uid = requireUserId()
            val convRef = db.collection("users").document(uid).collection("conversations").document()
            docPath = convRef.path
            val cleanTitle = title.trim().take(120).ifBlank { "New conversation" }
            val cleanPreview = preview.trim().take(240)
            val cleanMode = modeId.trim().take(40).ifBlank { "personal" }
            val cleanCustomLlm = customLlmId?.trim()?.take(128)?.takeIf { it.isNotBlank() }

            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("title", cleanTitle)
                put("lastMessagePreview", cleanPreview)
                put("modeId", cleanMode)
                if (cleanCustomLlm != null) {
                    put("customLlmId", cleanCustomLlm)
                }
                put("messageCount", 0)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            convRef.set(payload).await()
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
        attachedImage: Bitmap? = null,
        attachmentName: String? = null,
        citations: List<CitationSource> = emptyList(),
        customLlmId: String? = null,
        newMessageCount: Int,
        updatedTitle: String? = null
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val cleanContent = content.trim().take(20000)
            require(cleanContent.isNotEmpty()) { "Message content must not be empty" }
            val cleanMode = modeId.trim().take(40).ifBlank { "personal" }
            val cleanCustomLlm = customLlmId?.trim()?.take(128)?.takeIf { it.isNotBlank() }
            val cleanAttachmentName = attachmentName?.trim()?.take(160)?.takeIf { it.isNotBlank() }
            val cleanCitations = citations
                .filter { isSafeHttpUrl(it.uri) }
                .distinctBy { it.uri }
                .take(12)
                .map {
                    mapOf(
                        "title" to it.title.trim().take(120),
                        "uri" to it.uri.trim().take(500)
                    )
                }

            val encodedThumbnail = if (hasImageAttachment && attachedImage != null) {
                withContext(Dispatchers.Default) { encodeThumbnailBase64(attachedImage) }
            } else {
                null
            }

            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            docPath = msgRef.path

            val msgPayload = buildMap<String, Any> {
                put("userId", uid)
                put("role", role.name)
                put("content", cleanContent)
                put("modeId", cleanMode)
                put("isVoiceOrigin", isVoiceOrigin)
                put("hasImageAttachment", hasImageAttachment)
                if (encodedThumbnail != null) {
                    put("imageThumbnailBase64", encodedThumbnail)
                }
                if (cleanAttachmentName != null) {
                    put("attachmentName", cleanAttachmentName)
                }
                if (cleanCitations.isNotEmpty()) {
                    put("citations", cleanCitations)
                }
                put("createdAt", FieldValue.serverTimestamp())
            }
            msgRef.set(msgPayload).await()

            val convUpdate = mutableMapOf<String, Any>(
                "lastMessagePreview" to cleanContent.replace("\n", " ").take(240),
                "modeId" to cleanMode,
                "messageCount" to newMessageCount.coerceIn(0, 5000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanCustomLlm != null) {
                convUpdate["customLlmId"] = cleanCustomLlm
            }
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

    suspend fun deleteMessages(
        conversationId: String,
        messageIds: List<String>,
        remainingMessageCount: Int,
        fallbackPreview: String? = null
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val validIds = messageIds.filter { it.isNotBlank() && it.matches(Regex("^[a-zA-Z0-9_\\-]+$")) }
            if (validIds.isEmpty()) return Result.success(Unit)

            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            val batch = db.batch()
            validIds.forEach { msgId ->
                val ref = convRef.collection("messages").document(msgId)
                docPath = ref.path
                batch.delete(ref)
            }
            val convUpdate = mutableMapOf<String, Any>(
                "messageCount" to remainingMessageCount.coerceIn(0, 5000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!fallbackPreview.isNullOrBlank()) {
                convUpdate["lastMessagePreview"] = fallbackPreview.replace("\n", " ").take(240)
            }
            batch.update(convRef, convUpdate)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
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

    suspend fun setConversationPinned(conversationId: String, pinned: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            require(conversationId.isNotBlank())
            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            docPath = convRef.path
            convRef.update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameConversation(conversationId: String, newTitle: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            val cleanTitle = newTitle.trim().take(120)
            require(conversationId.isNotBlank() && cleanTitle.isNotEmpty()) {
                "Conversation title must not be blank"
            }
            val convRef = db.collection("users").document(uid)
                .collection("conversations").document(conversationId)
            docPath = convRef.path
            convRef.update(
                mapOf(
                    "title" to cleanTitle,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun encodeThumbnailBase64(bitmap: Bitmap): String? {
        return try {
            val maxSide = maxOf(bitmap.width, bitmap.height)
            val scaled = if (maxSide > MAX_THUMBNAIL_DIM) {
                val scale = MAX_THUMBNAIL_DIM.toFloat() / maxSide.toFloat()
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 68, out)
            val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            if (scaled !== bitmap) {
                scaled.recycle()
            }
            encoded.takeIf { it.length <= MAX_THUMBNAIL_BASE64_LEN }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeThumbnailBitmap(base64: String): Bitmap? {
        return try {
            val cleaned = base64.substringAfter("base64,", base64)
            val bytes = Base64.decode(cleaned, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }
}
