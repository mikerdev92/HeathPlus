package com.healthplus.shops.domain

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDate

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
