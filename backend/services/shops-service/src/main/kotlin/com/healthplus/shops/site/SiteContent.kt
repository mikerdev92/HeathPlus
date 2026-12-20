package com.healthplus.shops.site

import com.healthplus.common.error.ApiException
import com.healthplus.shops.admin.utc
import com.healthplus.shops.support.Auditor
import com.healthplus.shops.support.Caller
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

data class AboutView(val content: String?, val updatedAt: Instant?)

data class AboutRequest(@field:Size(max = SiteContent.ABOUT_MAX) val content: String?)

data class TeamMemberView(val id: Long, val name: String, val position: String, val intro: String?)

data class TeamMemberRequest(
    @field:NotBlank @field:Size(max = 40) val name: String?,
    @field:NotBlank @field:Size(max = 40) val position: String?,
    @field:Size(max = 300) val intro: String? = null,
)

data class TeamOrderRequest(@field:NotNull val ids: List<Long>?)

/**
 * Site content (Management information): the shop's About us text and its management team. Each has its own
 * permission (Modifying "About Us" content, Updating management team information); viewing is for any Site role.
 */
@Service
class SiteContent(private val jdbc: JdbcTemplate, private val audit: Auditor, private val clock: Clock) {
    @Transactional(readOnly = true)
    fun about(shopId: Long): AboutView = jdbc.query("SELECT content, updated_at FROM shop_about WHERE shop_id = ?", { rs, _ ->
        AboutView(rs.getString(1), rs.getTimestamp(2)?.toLocalDateTime()?.toInstant(ZoneOffset.UTC))
    }, shopId).firstOrNull() ?: AboutView(null, null)

    @Transactional
    fun saveAbout(caller: Caller, shopId: Long, content: String?): AboutView {
        val text = content?.trim()?.ifEmpty { null }
        val now = utc(Instant.now(clock))
        if (jdbc.update("UPDATE shop_about SET content = ?, updated_at = ? WHERE shop_id = ?", text, now, shopId) == 0) {
            jdbc.update("INSERT INTO shop_about (shop_id, content, updated_at) VALUES (?, ?, ?)", shopId, text, now)
        }
        audit.record(caller, "SITE_ABOUT", "ManagementInfo", shopId, shopId, "${text?.length ?: 0} characters")
        return about(shopId)
    }

    @Transactional(readOnly = true)
    fun team(shopId: Long): List<TeamMemberView> = jdbc.query(
        "SELECT id, name, position, intro FROM shop_team_members WHERE shop_id = ? ORDER BY sort_no, id",
        { rs, _ -> TeamMemberView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)) }, shopId,
    )

    @Transactional
    fun addMember(caller: Caller, shopId: Long, req: TeamMemberRequest): List<TeamMemberView> {
        val count = jdbc.queryForObject("SELECT COUNT(*) FROM shop_team_members WHERE shop_id = ?", Int::class.java, shopId) ?: 0
        if (count >= TEAM_MAX) throw ApiException.conflict("TEAM_FULL", "At most $TEAM_MAX team members")
        jdbc.update("INSERT INTO shop_team_members (shop_id, name, position, intro, sort_no, created_at) VALUES (?, ?, ?, ?, ?, ?)",
            shopId, req.name!!.trim(), req.position!!.trim(), req.intro?.trim()?.ifEmpty { null }, count, utc(Instant.now(clock)))
        audit.record(caller, "TEAM_ADD", "ManagementInfo", shopId, shopId, "${req.name.trim()} · ${req.position.trim()}")
        return team(shopId)
    }

    @Transactional
    fun editMember(caller: Caller, shopId: Long, id: Long, req: TeamMemberRequest): List<TeamMemberView> {
        val n = jdbc.update("UPDATE shop_team_members SET name = ?, position = ?, intro = ? WHERE id = ? AND shop_id = ?",
            req.name!!.trim(), req.position!!.trim(), req.intro?.trim()?.ifEmpty { null }, id, shopId)
        if (n == 0) throw ApiException.notFound("Team member")
        audit.record(caller, "TEAM_EDIT", "ManagementInfo", shopId, shopId, "${req.name.trim()} · ${req.position.trim()}")
        return team(shopId)
    }

    @Transactional
    fun deleteMember(caller: Caller, shopId: Long, id: Long): List<TeamMemberView> {
        val name = team(shopId).firstOrNull { it.id == id }?.name ?: throw ApiException.notFound("Team member")
        jdbc.update("DELETE FROM shop_team_members WHERE id = ? AND shop_id = ?", id, shopId)
        audit.record(caller, "TEAM_DELETE", "ManagementInfo", shopId, shopId, name)
        return team(shopId)
    }

    /** New order: [ids] top to bottom (members left out keep their place after them). */
    @Transactional
    fun reorder(caller: Caller, shopId: Long, ids: List<Long>): List<TeamMemberView> {
        val current = team(shopId).map { it.id }
        val order = ids.filter { it in current }.distinct() + current.filter { it !in ids }
        order.forEachIndexed { i, id -> jdbc.update("UPDATE shop_team_members SET sort_no = ? WHERE id = ? AND shop_id = ?", i, id, shopId) }
        audit.record(caller, "TEAM_ORDER", "ManagementInfo", shopId, shopId)
        return team(shopId)
    }

    companion object {
        const val ABOUT_MAX = 2000
        const val TEAM_MAX = 30
    }
}
