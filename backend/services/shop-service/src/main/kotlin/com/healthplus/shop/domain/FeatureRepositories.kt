package com.healthplus.shop.domain

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDate

interface BillRepository : JpaRepository<Bill, Long>, JpaSpecificationExecutor<Bill> {
    fun findByBillNoAndShopId(billNo: String, shopId: Long): Bill?
    fun findByBillNo(billNo: String): Bill?
    fun findFirstByShopIdAndSourceTypeAndSourceIdOrderByIdDesc(shopId: Long, sourceType: String, sourceId: Long): Bill?

    @Query("select b.status as key, count(b) as count from Bill b where b.shopId = :shopId group by b.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>
}

interface DepositRepository : JpaRepository<WalletDeposit, Long>, JpaSpecificationExecutor<WalletDeposit>

interface LowestRequestRepository : JpaRepository<LowestRequest, Long>, JpaSpecificationExecutor<LowestRequest>

interface MinPriceRequestRepository : JpaRepository<MinPriceRequest, Long>, JpaSpecificationExecutor<MinPriceRequest> {
    fun findByShopId(shopId: Long): List<MinPriceRequest>
    fun findByProductId(productId: Long): MinPriceRequest?
}

interface PhotoRequestRepository : JpaRepository<PhotoRequest, Long>, JpaSpecificationExecutor<PhotoRequest> {
    fun findByIdAndShopId(id: Long, shopId: Long): PhotoRequest?

    @Query("select p.status as key, count(p) as count from PhotoRequest p where p.shopId = :shopId group by p.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>
}

interface TrashClassRepository : JpaRepository<TrashClass, Long> {
    fun findByShopIdOrderById(shopId: Long): List<TrashClass>
    fun findByIdAndShopId(id: Long, shopId: Long): TrashClass?
    fun existsByShopIdAndNameIgnoreCase(shopId: Long, name: String): Boolean
}

interface ShopNoticeRepository : JpaRepository<ShopNotice, Long> {
    fun findByShopIdAndImageOrderById(shopId: Long, image: Boolean): List<ShopNotice>
    fun findByIdAndShopId(id: Long, shopId: Long): ShopNotice?
}

interface AdRepository : JpaRepository<Ad, Long>, JpaSpecificationExecutor<Ad> {
    fun findByIdAndShopId(id: Long, shopId: Long): Ad?
}

interface ClassThemeRepository : JpaRepository<ClassTheme, Long>

interface ClassificationRepository : JpaRepository<Classification, Long>

interface ClassThemeItemRepository : JpaRepository<ClassThemeItem, ThemeItemId> {
    @Query("select i from ClassThemeItem i order by i.id.themeId, i.position")
    fun allOrdered(): List<ClassThemeItem>
}

interface ShopClassificationRepository : JpaRepository<ShopClassification, ShopClassificationId> {
    @Query("select s from ShopClassification s where s.id.shopId = :shopId")
    fun ofShop(@Param("shopId") shopId: Long): List<ShopClassification>
}

interface ClassificationProductRepository : JpaRepository<ClassificationProduct, Long>, JpaSpecificationExecutor<ClassificationProduct> {
    fun findByShopIdAndClassificationId(shopId: Long, classificationId: Long): List<ClassificationProduct>

    @Query("select c.classificationId as key, count(c) as count from ClassificationProduct c where c.shopId = :shopId group by c.classificationId")
    fun countByClassification(@Param("shopId") shopId: Long): List<IdCount>

    @Modifying
    @Query("delete from ClassificationProduct c where c.shopId = :shopId and c.classificationId = :classId and c.productId in :ids")
    fun remove(@Param("shopId") shopId: Long, @Param("classId") classId: Long, @Param("ids") ids: Collection<Long>): Int
}

interface IdCount {
    val key: Long
    val count: Long
}

interface BundleRepository : JpaRepository<Bundle, Long> {
    fun findByIdAndShopId(id: Long, shopId: Long): Bundle?

    @EntityGraph(attributePaths = ["items"])
    @Query("select distinct b from Bundle b where b.shopId = :shopId")
    fun allOfShop(@Param("shopId") shopId: Long): List<Bundle>

    @Query("select b.bundleNo from Bundle b where b.shopId = :shopId")
    fun numbers(@Param("shopId") shopId: Long): List<String>
}

interface PreferentialRepository : JpaRepository<Preferential, Long>, JpaSpecificationExecutor<Preferential> {
    fun findByShopId(shopId: Long): List<Preferential>
    fun findByProductIdIn(productIds: Collection<Long>): List<Preferential>
}

interface PriceReductionRepository : JpaRepository<PriceReduction, Long> {
    fun findByShopId(shopId: Long): List<PriceReduction>
    fun findByIdAndShopId(id: Long, shopId: Long): PriceReduction?

    @Query(
        "select count(r) from PriceReduction r where r.productId = :productId and r.endDay >= :start and r.startDay <= :end",
    )
    fun overlapping(@Param("productId") productId: Long, @Param("start") start: LocalDate, @Param("end") end: LocalDate): Long
}

interface ScoreEntryRepository : JpaRepository<ScoreEntry, Long>, JpaSpecificationExecutor<ScoreEntry> {
    fun findFirstByShopIdOrderByIdDesc(shopId: Long): ScoreEntry?
}

interface DeliverySettingsRepository : JpaRepository<DeliverySettingsRow, Long>

interface DeliveryRegionRepository : JpaRepository<DeliveryRegion, Long> {
    fun findByShopIdOrderById(shopId: Long): List<DeliveryRegion>
    fun findByIdAndShopId(id: Long, shopId: Long): DeliveryRegion?
}

interface ManagementInfoRepository : JpaRepository<ManagementInfoRow, Long>

interface FaqRepository : JpaRepository<FaqItem, Long> {
    @Query("select f from FaqItem f order by f.type, f.position, f.id")
    fun allOrdered(): List<FaqItem>
}
