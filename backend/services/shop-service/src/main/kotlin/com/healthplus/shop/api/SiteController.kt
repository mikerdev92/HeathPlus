package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.site.AboutRequest
import com.healthplus.shop.site.AboutView
import com.healthplus.shop.site.SiteContent
import com.healthplus.shop.site.TeamMemberRequest
import com.healthplus.shop.site.TeamMemberView
import com.healthplus.shop.site.TeamOrderRequest
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid

/** Site content: About us and the management team. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Site", description = "About us text and management team")
class SiteController(private val site: SiteContent, private val context: ShopContext) {
    @GetMapping("/site/about")
    fun about(caller: Caller): ApiResponse<AboutView> = ApiResponse.ok(site.about(context.of(caller).id))

    @PutMapping("/site/about")
    @Operation(summary = "About us text (at most 2000 characters; empty clears it)")
    fun saveAbout(caller: Caller, @Valid @RequestBody req: AboutRequest): ApiResponse<AboutView> =
        ApiResponse.ok(site.saveAbout(caller, context.writable(caller).id, req.content))

    @GetMapping("/site/team")
    fun team(caller: Caller): ApiResponse<List<TeamMemberView>> = ApiResponse.ok(site.team(context.of(caller).id))

    @PostMapping("/site/team")
    @Operation(summary = "Add a team member (at most 30; TEAM_FULL)")
    fun add(caller: Caller, @Valid @RequestBody req: TeamMemberRequest): ApiResponse<List<TeamMemberView>> =
        ApiResponse.ok(site.addMember(caller, context.writable(caller).id, req))

    @PutMapping("/site/team/order")
    fun reorder(caller: Caller, @Valid @RequestBody req: TeamOrderRequest): ApiResponse<List<TeamMemberView>> =
        ApiResponse.ok(site.reorder(caller, context.writable(caller).id, req.ids!!))

    @PutMapping("/site/team/{id:\\d+}")
    fun edit(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: TeamMemberRequest): ApiResponse<List<TeamMemberView>> =
        ApiResponse.ok(site.editMember(caller, context.writable(caller).id, id, req))

    @DeleteMapping("/site/team/{id:\\d+}")
    fun delete(caller: Caller, @PathVariable id: Long): ApiResponse<List<TeamMemberView>> =
        ApiResponse.ok(site.deleteMember(caller, context.writable(caller).id, id))
}
