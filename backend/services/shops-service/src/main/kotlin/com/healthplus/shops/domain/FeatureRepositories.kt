package com.healthplus.shops.domain

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDate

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

interface ScoreEntryRepository : JpaRepository<ScoreEntry, Long>, JpaSpecificationExecutor<ScoreEntry> {
    fun findFirstByShopIdOrderByIdDesc(shopId: Long): ScoreEntry?
}

interface DeliverySettingsRepository : JpaRepository<DeliverySettingsRow, Long>

interface DeliveryRegionRepository : JpaRepository<DeliveryRegion, Long> {
    fun findByShopIdOrderById(shopId: Long): List<DeliveryRegion>
    fun findByIdAndShopId(id: Long, shopId: Long): DeliveryRegion?
}

interface ManagementInfoRepository : JpaRepository<ManagementInfoRow, Long>

interface IdCount {
    val key: Long
    val count: Long
}
