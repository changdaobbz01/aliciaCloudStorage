package com.alicia.cloudstorage.phone.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import java.security.MessageDigest
import java.util.UUID

private const val RAG_CONVERSATION_STORE_NAME = "alicia_mobile_rag_conversation"

private val Context.ragConversationDataStore: DataStore<Preferences> by preferencesDataStore(
    name = RAG_CONVERSATION_STORE_NAME,
)

/** A bounded checkpoint for the current conversation, without credentials or executable actions. */
internal data class RagConversationCheckpoint(
    val conversationId: String? = null,
    val draft: String = "",
    val pendingMessage: String? = null,
    val retryMessage: String? = null,
    val folderId: Long? = null,
    val folderPath: String = "根目录",
    val messagesJson: String? = null,
)

internal class RagConversationStore(context: Context, scope: String) {
    private val store = context.applicationContext.ragConversationDataStore
    private val gson = Gson()
    private val writer = UUID.randomUUID().toString()
    private val activeWriterKey = stringPreferencesKey("active_writer")
    private val checkpointKey = stringPreferencesKey("checkpoint_" + MessageDigest.getInstance("SHA-256")
        .digest(scope.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) })

    suspend fun claim(): RagConversationCheckpoint {
        var checkpoint = RagConversationCheckpoint()
        store.edit { preferences ->
            checkpoint = preferences[checkpointKey]?.takeIf { it.length <= MAX_CHECKPOINT_CHARS }
                ?.let { raw -> runCatching { gson.fromJson(raw, RagConversationCheckpoint::class.java) }.getOrNull() }
                ?: RagConversationCheckpoint()
            preferences[activeWriterKey] = writer
            // The old unscoped ID has no trustworthy account/service ownership.
            preferences.remove(stringPreferencesKey("conversation_id"))
        }
        return checkpoint
    }

    suspend fun save(checkpoint: RagConversationCheckpoint) {
        val raw = gson.toJson(checkpoint).let {
            if (it.length <= MAX_CHECKPOINT_CHARS) it else gson.toJson(checkpoint.copy(messagesJson = null))
        }
        store.edit { preferences ->
            // A response from a previous login or service must not replace the active checkpoint.
            if (preferences[activeWriterKey] == writer) preferences[checkpointKey] = raw
        }
    }

    suspend fun clearConversation() = save(RagConversationCheckpoint())

    companion object {
        private const val MAX_CHECKPOINT_CHARS = 131_072

        fun scope(userId: Long, apiBaseUrl: String, ragBaseUrl: String): String =
            "$userId\n${apiBaseUrl.trim().trimEnd('/')}\n${ragBaseUrl.trim().trimEnd('/')}"
    }
}
