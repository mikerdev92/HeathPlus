package com.healthplus.app.data.suggestion

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.MessageDto
import com.healthplus.app.data.remote.shop.MessageTextDto
import com.healthplus.app.data.remote.shop.NewThreadDto
import com.healthplus.app.data.remote.shop.ShopThreadApi
import com.healthplus.app.data.remote.shop.ThreadDto
import com.healthplus.app.data.remote.shop.ThreadPageDto
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.ChatMessage
import com.healthplus.app.domain.MessageSender
import com.healthplus.app.domain.SuggestionThread
import com.healthplus.app.domain.ThreadChannel
import com.healthplus.app.domain.ThreadFilter
import com.healthplus.app.domain.ThreadPage
import com.healthplus.app.domain.ThreadStatus
import com.healthplus.app.domain.ThreadTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** One list load and how many messages arrived in the listed conversations since the previous load. */
data class ThreadLoad(val loaded: Loaded<ThreadPage>, val newMessages: Int)

/**
 * Suggestion Box conversations (Users ↔ Company, Company ↔ Administration Department, Petition box) from shops-service.
 * Lists and each chat's latest messages are cached for offline viewing. Nothing arrives in real time: the shop checks
 * for new messages by pulling a list or chat, which asks the server for messages newer than the last one shown.
 */
@Singleton
class ThreadRepository @Inject constructor(
    private val api: ShopThreadApi,
    private val cached: CachedCall,
) {
    private val known = ConcurrentHashMap<Long, SuggestionThread>()
    private val _changes = MutableStateFlow(0)

    /** Bumped when a message is sent or a conversation started: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Conversations of [channel] in [tab] matching [query] and [filter], the latest message first (whole list, ≤ 500). */
    suspend fun page(channel: ThreadChannel, tab: ThreadTab, query: String, filter: ThreadFilter): ThreadLoad {
        val q = query.trim().ifEmpty { null }
        val key = "threads.$channel.$tab.$q.${filter.sender}.${filter.from}.${filter.to}"
        val items = mutableListOf<ThreadDto>()
        var counts: Map<String, Long> = emptyMap()
        var first: Loaded<ThreadPageDto>? = null
        var page = 1
        while (true) {
            val l = cached.get("$key.$page", ThreadPageDto.serializer()) {
                api.threads(channel.name, tab.status?.name, q, filter.sender?.name, filter.from, filter.to,
                    TimeZone.getDefault().id, page, PAGE)
            }
            if (first == null) first = l
            val data = l.data ?: break
            if (page == 1) counts = data.counts
            items += data.page.items
            if (items.size >= data.page.total || data.page.items.isEmpty() || page >= MAX_PAGES) break
            page++
        }
        val head = first!!
        if (head.data == null) return ThreadLoad(Loaded(null, head.fromCache, head.savedAt, head.failure), 0)
        var arrived = 0
        val threads = items.map { dto ->
            dto.toDomain().also { t ->
                known.put(t.id, t)?.let { before -> if (t.messages > before.messages) arrived += t.messages - before.messages }
            }
        }
        val page0 = ThreadPage(threads, ThreadTab.of(channel).associateWith { t -> (counts[t.name] ?: 0L).toInt() })
        return ThreadLoad(Loaded(page0, head.fromCache, head.savedAt, head.failure), arrived)
    }

    /** A conversation seen in a list, or null. */
    fun thread(id: Long): SuggestionThread? = known[id]

    /** The conversation from the server (or the saved copy offline). */
    suspend fun refreshThread(id: Long): Loaded<SuggestionThread> {
        val l = cached.get("thread.$id", ThreadDto.serializer()) { api.thread(id) }
        val t = l.data?.toDomain()?.also { known[id] = it }
        return Loaded(t, l.fromCache, l.savedAt, l.failure)
    }

    /** The latest [CHAT_PAGE] messages as our shop sees them, oldest first (the other side's only once approved). */
    suspend fun latest(id: Long): Loaded<List<ChatMessage>> {
        val l = cached.get("messages.$id", ListSerializer(MessageDto.serializer())) { api.messages(id, null, null, CHAT_PAGE) }
        return Loaded(l.data?.map { it.toDomain() }, l.fromCache, l.savedAt, l.failure)
    }

    /** Up to [CHAT_PAGE] messages before message [beforeId]. */
    suspend fun older(id: Long, beforeId: Long): ApiResult<List<ChatMessage>> =
        map(safeApiCall { api.messages(id, beforeId, null, CHAT_PAGE) })

    /** Messages that arrived after message [afterId] (up to 100). */
    suspend fun newer(id: Long, afterId: Long?): ApiResult<List<ChatMessage>> =
        map(safeApiCall { if (afterId == null) api.messages(id, null, null, CHAT_PAGE) else api.messages(id, null, afterId, 100) })

    /** The products the conversation's customer ordered here (empty for other conversations). */
    suspend fun customerItems(id: Long) = safeApiCall { api.items(id) }

    /** Sends [text] (refused by the server for a completed conversation: CONVERSATION_COMPLETED). */
    suspend fun send(id: Long, text: String): ApiResult<ChatMessage> =
        when (val r = safeApiCall { api.send(id, MessageTextDto(text.trim())) }) {
            is ApiResult.Success -> { _changes.value++; ApiResult.Success(r.data.toDomain()) }
            is ApiResult.Failure -> r
        }

    /** Starts a conversation in [channel]; returns its id. */
    suspend fun start(channel: ThreadChannel, purpose: String, content: String): ApiResult<Long> =
        when (val r = safeApiCall { api.start(NewThreadDto(purpose.trim(), content.trim(), channel.name)) }) {
            is ApiResult.Success -> { known[r.data.id] = r.data.toDomain(); _changes.value++; ApiResult.Success(r.data.id) }
            is ApiResult.Failure -> r
        }

    private fun map(r: ApiResult<List<MessageDto>>): ApiResult<List<ChatMessage>> = when (r) {
        is ApiResult.Success -> ApiResult.Success(r.data.map { it.toDomain() })
        is ApiResult.Failure -> r
    }

    companion object {
        /** Messages shown at first and added per pull at the top. */
        const val CHAT_PAGE = 15
        private const val PAGE = 100
        private const val MAX_PAGES = 5
    }
}

private fun sender(s: String) = if (s == "SHOP") MessageSender.SHOP else MessageSender.OTHER

private fun ThreadDto.toDomain() = SuggestionThread(
    id = id,
    channel = runCatching { ThreadChannel.valueOf(channel) }.getOrDefault(ThreadChannel.USERS),
    status = runCatching { ThreadStatus.valueOf(status) }.getOrDefault(ThreadStatus.DISCUSSING),
    title = title,
    lastSender = sender(lastSender),
    lastSenderName = if (lastSender == "SHOP") "" else lastSenderName.orEmpty(),
    lastAt = IsoTime.localMinute(lastAt),
    summary = summary,
    messages = messages,
)

private fun MessageDto.toDomain() = ChatMessage(
    id = id,
    sender = sender(sender),
    // Our own messages show as "Me".
    senderName = if (sender == "SHOP") "" else senderName.orEmpty(),
    text = text,
    at = IsoTime.localMinute(at),
    approved = approved,
)
