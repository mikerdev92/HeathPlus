package com.healthplus.app.data.faq

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.FaqDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.domain.FaqItem
import com.healthplus.app.domain.FaqLink
import com.healthplus.app.domain.FaqType
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/** FAQ from shops-service (the platform edits it on the admin website); saved for offline reading. */
@Singleton
class FaqRepository @Inject constructor(private val api: ShopFeatureApi, cached: CachedCall) {
    val sync = Synced(emptyList<FaqItem>()) {
        cached.get("faq", ListSerializer(FaqDto.serializer())) { api.faq() }.map { l ->
            l.mapNotNull { d -> enumOrNull<FaqType>(d.type)?.let { FaqItem(d.id, it, d.question, d.answer, enumOr(d.link, FaqLink.SETTINGS)) } }
        }
    }

    /** Question count per type, in type order. */
    fun counts(items: List<FaqItem> = sync.current): Map<FaqType, Int> = FaqType.entries.associateWith { t -> items.count { it.type == t } }

    /** The first questions of every type (a preview on the type list). */
    fun previews(per: Int, items: List<FaqItem> = sync.current): Map<FaqType, List<String>> =
        FaqType.entries.associateWith { t -> items.filter { it.type == t }.take(per).map { it.question } }

    /** Questions of [type] matching [query] (question or answer). */
    fun items(type: FaqType, query: String, items: List<FaqItem> = sync.current): List<FaqItem> {
        val q = query.trim()
        return items.filter { it.type == type && (q.isEmpty() || it.question.contains(q, true) || it.answer.contains(q, true)) }
    }
}
