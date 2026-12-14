package com.healthplus.app.data.ad

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ClassProduct
import com.healthplus.app.domain.ClassProductFilter
import com.healthplus.app.domain.ClassProductStatus
import com.healthplus.app.domain.ClassificationService
import com.healthplus.app.domain.ClassificationTheme
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Classification services, grouped in themes (For holiday, For farmers, For baby…): example data (works offline)
 * until the ad API exists.
 */
@Singleton
class ClassificationServiceRepository @Inject constructor() {
    private val services: List<ClassificationService> = build()
    /** Products per classification id (example data; removals change it). */
    private val entries: MutableMap<Long, MutableList<ClassProduct>> =
        services.associate { it.id to productsOf(it).mapIndexed { i, l -> ClassProduct(l, statusOf(it.id, i)) }.toMutableList() }.toMutableMap()
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Themes whose name or description contains [query]. */
    fun themes(query: String): List<ClassificationTheme> {
        val q = query.trim()
        return THEMES.mapIndexed { i, t ->
            ClassificationTheme(i + 1L, t.name, t.description, t.icon, t.classifications.size)
        }.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true) }
    }

    fun theme(id: Long): ClassificationTheme? = themes("").firstOrNull { it.id == id }

    /** The theme's classifications whose name or group contains [query], in catalogue order. */
    fun list(themeId: Long, query: String): List<ClassificationService> {
        val names = THEMES.getOrNull((themeId - 1).toInt())?.classifications.orEmpty().toSet()
        val q = query.trim()
        return services.filter {
            it.name in names && (q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.group.contains(q, ignoreCase = true))
        }.map { it.copy(products = entries[it.id]?.size ?: 0) }
    }

    fun service(id: Long): ClassificationService? = services.firstOrNull { it.id == id }

    /**
     * Products in classification [id] matching [query] (name or number), review [status] (null = all), product
     * [kind] (null = all) and stock [filter].
     */
    fun products(id: Long, query: String, status: ClassProductStatus?, kind: ProductKind?, filter: ClassProductFilter): List<ClassProduct> {
        val q = query.trim()
        return entries[id].orEmpty().filter { e ->
            val p = e.listing.product
            (q.isEmpty() || p.name.contains(q, ignoreCase = true) || p.number.contains(q, ignoreCase = true)) &&
                (status == null || e.status == status) && (kind == null || p.kind == kind) &&
                when (filter) {
                    ClassProductFilter.ALL -> true
                    ClassProductFilter.IN_STOCK -> (e.listing.stock ?: 0) > 0
                    ClassProductFilter.OUT_OF_STOCK -> (e.listing.stock ?: 0) <= 0
                    ClassProductFilter.NO_PRICE -> e.listing.price == null
                }
        }
    }

    /** All product ids in classification [id]. */
    fun productIds(id: Long): List<Long> = entries[id].orEmpty().map { it.listing.product.id }

    /** Puts products [productIds] in classification [id], waiting for review (Submitted). */
    fun add(id: Long, productIds: Collection<Long>) {
        val list = entries.getOrPut(id) { mutableListOf() }
        val have = list.map { it.listing.product.id }.toSet()
        val added = productIds.filter { it !in have }.mapNotNull { pid -> LISTINGS.firstOrNull { it.product.id == pid } }
        if (added.isEmpty()) return
        list.addAll(0, added.map { ClassProduct(it, ClassProductStatus.SUBMITTED) })
        _changes.value++
    }

    /** Takes products [productIds] out of classification [id]. */
    fun remove(id: Long, productIds: Collection<Long>) {
        if (entries[id]?.removeAll { it.listing.product.id in productIds } == true) _changes.value++
    }

    private class Theme(val name: String, val description: String, val icon: String, val classifications: List<String>)

    private companion object {
        val LISTINGS: List<Listing> = ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING }

        val CATALOGUE = listOf(
            Triple("Medicine", ProductKind.MEDICINE, listOf("Cold & flu", "Pain relief", "Digestive health", "Allergy", "Cough & throat", "Eye & ear care", "First aid")),
            Triple("Vitamins", ProductKind.VITAMIN, listOf("Multivitamins", "Vitamin C", "Vitamin D & calcium", "Fish oil", "Probiotics", "Children's vitamins")),
            Triple("Devices", ProductKind.DEVICE, listOf("Blood pressure monitors", "Thermometers", "Blood glucose meters", "Nebulizers", "Pulse oximeters")),
            Triple("Masks", ProductKind.MASK, listOf("Medical masks", "N95 respirators", "Children's masks")),
            Triple("Care", ProductKind.CARE, listOf("Skin care", "Baby care", "Oral care", "Hand sanitizer", "Senior care", "Women's health")),
        )

        val THEMES = listOf(
            Theme("For holiday", "Gifts and health kits for the holidays.", "gift",
                listOf("Multivitamins", "Vitamin C", "Fish oil", "Skin care", "Blood pressure monitors", "Cold & flu")),
            Theme("For farmers", "Outdoor work: first aid, sun and skin care, pain relief.", "plant",
                listOf("First aid", "Pain relief", "Skin care", "Hand sanitizer", "N95 respirators", "Eye & ear care")),
            Theme("For baby", "Babies and young children.", "baby_carriage",
                listOf("Baby care", "Children's vitamins", "Children's masks", "Thermometers", "Allergy")),
            Theme("For seniors", "Daily care and health checks for older people.", "heart",
                listOf("Senior care", "Blood pressure monitors", "Blood glucose meters", "Vitamin D & calcium", "Pulse oximeters", "Pain relief")),
            Theme("For women", "Women's health and beauty.", "gender_female",
                listOf("Women's health", "Skin care", "Vitamin D & calcium", "Probiotics", "Multivitamins")),
            Theme("For students", "Exam season and school days.", "school",
                listOf("Multivitamins", "Fish oil", "Eye & ear care", "Medical masks", "Cough & throat")),
            Theme("For sports", "Before and after exercise.", "run",
                listOf("Pain relief", "First aid", "Vitamin C", "Probiotics", "Pulse oximeters")),
            Theme("For travel", "A small kit for the road.", "plane",
                listOf("Digestive health", "First aid", "Medical masks", "Hand sanitizer", "Cold & flu", "Oral care")),
        )

        /**
         * [ClassificationService.products] products of the classification's type (starting at a place that depends
         * on its name), plus two of other types, so the type tabs have something to show.
         */
        fun productsOf(c: ClassificationService): List<Listing> {
            val all = LISTINGS.filter { it.product.kind == c.kind }
            val others = LISTINGS.filter { it.product.kind != c.kind }
            if (all.isEmpty()) return emptyList()
            val from = Math.floorMod(c.name.hashCode(), all.size)
            val o = Math.floorMod(c.name.hashCode() * 31, others.size.coerceAtLeast(1))
            return (all.drop(from) + all.take(from)).take(c.products) + others.drop(o).take(2)
        }

        /** Example review states: mostly approved, some submitted, a few rejected. */
        fun statusOf(id: Long, i: Int): ClassProductStatus = when ((id.toInt() + i) % 6) {
            4 -> ClassProductStatus.SUBMITTED
            5 -> ClassProductStatus.REJECTED
            else -> ClassProductStatus.APPROVED
        }

        fun build(): List<ClassificationService> {
            var id = 0L
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            return CATALOGUE.flatMap { (group, kind, names) ->
                val ofKind = LISTINGS.count { it.product.kind == kind }
                names.map { name ->
                    val i = (id++).toInt()
                    val on = i % 3 == 0
                    ClassificationService(
                        id = id, group = group, name = name, kind = kind,
                        products = minOf(ofKind, 2 + (i * 7) % 21), inService = on,
                        until = if (on) day.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 3 + i % 20) }.time) else null,
                    )
                }
            }
        }
    }
}
