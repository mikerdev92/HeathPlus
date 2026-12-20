package com.healthplus.finance

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.finance.domain.BillStatus
import com.healthplus.finance.domain.DepositStatus
import com.healthplus.finance.shop.ShopAccessResolver
import com.healthplus.finance.support.Caller
import com.healthplus.kit.DecisionRequest
import io.swagger.v3.oas.annotations.Operation
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

/** The app's Financial pages: the shop's wallet, bills and deposits (owner, or staff through X-Shop-Id). */
@RestController
@Validated
@RequestMapping("/api/shop")
class ShopFinanceController(private val finance: FinanceService, private val access: ShopAccessResolver) {
    @GetMapping("/wallet")
    fun wallet(caller: Caller): ApiResponse<WalletView> = ApiResponse.ok(finance.wallet(access.read(caller)))

    @GetMapping("/bills")
    @Operation(summary = "Bills of one status (all when omitted), newest first, with counts per status")
    fun bills(
        caller: Caller, @RequestParam(required = false) status: BillStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BillPageView> = ApiResponse.ok(finance.bills(access.read(caller), status, q, page, size))

    @GetMapping("/bills/{number}")
    fun bill(caller: Caller, @PathVariable number: String): ApiResponse<BillView> = ApiResponse.ok(finance.bill(access.read(caller), number))

    @PostMapping("/bills/{number}/actions/pay")
    @Operation(summary = "Pay a bill. Shop wallet: settled at once (409 INSUFFICIENT_BALANCE); other methods wait for the platform's confirmation")
    fun payBill(caller: Caller, @PathVariable number: String, @Valid @RequestBody req: PayBillRequest): ApiResponse<BillView> =
        ApiResponse.ok(finance.pay(caller, access.write(caller), number, req.method!!))

    @GetMapping("/deposits")
    fun deposits(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<DepositView>> = ApiResponse.ok(finance.deposits(access.read(caller), null, page, size))

    @PostMapping("/deposits")
    @Operation(summary = "Request a wallet deposit; the balance changes once the platform confirms it")
    @ResponseStatus(HttpStatus.CREATED)
    fun deposit(caller: Caller, @Valid @RequestBody req: DepositRequest): ApiResponse<DepositView> =
        ApiResponse.ok(finance.requestDeposit(caller, access.write(caller), req))
}

/** Admin website: every shop's bills and deposits. */
@RestController
@Validated
@RequestMapping("/api/admin")
class AdminFinanceController(private val finance: FinanceService) {
    @GetMapping("/bills")
    fun bills(
        caller: Caller, @RequestParam(required = false) status: BillStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BillPageView> {
        caller.requireStaff()
        return ApiResponse.ok(finance.bills(null, status, q, page, size))
    }

    @PostMapping("/bills/{number}/actions/confirm")
    @Operation(summary = "Confirm a bill's payment arrived (WAITING_CONFIRM → COMPLETED)")
    fun confirmBill(caller: Caller, @PathVariable number: String): ApiResponse<BillView> = ApiResponse.ok(finance.confirm(caller.requireAdmin(), number))

    @GetMapping("/deposits")
    fun deposits(
        caller: Caller, @RequestParam(required = false) status: DepositStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<DepositView>> {
        caller.requireStaff()
        return ApiResponse.ok(finance.deposits(null, status, page, size))
    }

    @PutMapping("/deposits/{id}/decision")
    @Operation(summary = "APPROVED completes a pending deposit (adds to the shop wallet); REJECTED fails it")
    fun decideDeposit(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<DepositView> =
        ApiResponse.ok(finance.decideDeposit(caller.requireAdmin(), id, req.approved))
}

/** Internal (other services → finance-service; not routed by the gateway). */
@RestController
@Validated
@RequestMapping("/internal")
class InternalFinanceController(private val finance: FinanceService) {
    @GetMapping("/wallets/{shopId}")
    fun wallet(@PathVariable shopId: Long): WalletView = finance.wallet(shopId)

    @PostMapping("/wallets/{shopId}/actions/debit")
    @Operation(summary = "Take RMB from the wallet (409 INSUFFICIENT_BALANCE); the same ref twice debits once")
    fun debit(@PathVariable shopId: Long, @Valid @RequestBody req: WalletMoveRequest): WalletView = finance.move(shopId, req, credit = false)

    @PostMapping("/wallets/{shopId}/actions/credit")
    @Operation(summary = "Give RMB back to the wallet (a reversed debit); the same ref twice credits once")
    fun credit(@PathVariable shopId: Long, @Valid @RequestBody req: WalletMoveRequest): WalletView = finance.move(shopId, req, credit = true)

    @PostMapping("/bills")
    @Operation(summary = "Issue a paid service's bill; idempotent per (shop, kind, sourceType, sourceId)")
    fun issue(@Valid @RequestBody req: IssueBillRequest): BillView =
        finance.issue(req.shopId!!, req.kind!!, req.amount!!, req.sourceType!!.trim(), req.sourceId!!)

    @GetMapping("/bills/by-source")
    fun bySource(@RequestParam shopId: Long, @RequestParam sourceType: String, @RequestParam sourceId: Long): BillView =
        finance.billBySource(shopId, sourceType, sourceId)

    @PostMapping("/bills/{number}/actions/pay-wallet")
    fun payFromWallet(@PathVariable number: String, @Valid @RequestBody req: InternalPayRequest): BillView {
        val roles = req.actorRoles.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return finance.pay(Caller(req.actorId, roles), req.shopId!!, number, com.healthplus.finance.domain.BillPayMethod.SHOP_WALLET)
    }

    @DeleteMapping("/bills/{number}")
    @Operation(summary = "Withdraw an unpaid bill whose paid service was not created")
    fun cancel(@PathVariable number: String, @RequestParam shopId: Long) = finance.cancelUnpaid(shopId, number)

    @GetMapping("/bills/counts")
    fun billCounts(@RequestParam shopId: Long): Map<String, Long> = finance.billCounts(shopId)
}
