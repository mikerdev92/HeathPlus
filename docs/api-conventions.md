# API conventions

One style for every HTTP API in the project: the public `/api/**` endpoints of every service, the `/internal/**`
endpoints services call on each other, and the Android app's and admin website's clients. Applied across the project
on 2026-12-20; see "Applied" below for the decisions made and what is not applied yet.

## 1. Paths

- Plural nouns, kebab-case: `/api/shop/photo-requests/{id}`. No verbs in paths, except the named actions in §3.
- Ids in the path, filters in the query: `GET /api/shop/orders?status=ACCEPTED&page=1&size=20`.
- A sub-resource for one part of a thing: `/api/shop/listings/{id}/price`.
- Prefixes stay as they are: `/api/shop/**` (app, shop side), `/api/admin/**` (admin website), `/api/auth/**`,
  `/api/users/**`, `/api/notices/**`, `/internal/**` (service to service, never routed by the gateway).

## 2. Reading and setting data (get/set)

| Task | Method and path | Answer |
|---|---|---|
| Get a list | `GET /things?filters&page&size` | `PageResult` (items, total, page, size) |
| Get one | `GET /things/{id}` | the thing |
| Get a part (status, price, settings…) | `GET /things/{id}/{part}` | the part |
| Create | `POST /things` | `201` + the new thing |
| Replace a whole thing | `PUT /things/{id}` | the thing |
| Set one part | `PUT /things/{id}/{part}` with the full new value | the thing |
| Change some fields | `PATCH /things/{id}` with only those fields | the thing |
| Delete | `DELETE /things/{id}` | `204` |
| Counts for tabs | `GET /things/counts?filters` | `{ "ALL": n, "<STATUS>": n, … }` |

`PUT` and `PATCH` are always idempotent: sending the same body twice leaves the same result.

## 3. Status: checking and changing it

- **Check:** `GET /things/{id}/status` returns `{ "status": "…", "since": "…", "reason": "…" }`. A list's status
  counts come from `GET /things/counts`.
- **Set directly** (the caller picks the new status, as in an admin enabling a user):
  `PUT /things/{id}/status` with `{ "status": "DISABLED", "reason": "…" }`.
- **Workflow decisions** (approve or reject a submission, a review, a request):
  `PUT /things/{id}/decision` with `{ "decision": "APPROVED" | "REJECTED", "reason": "…" }`. This one form replaces
  `/decide`, `/approve` and `/reject`.
- **Actions that are not a field** (pay, print, cancel an order, resend): `POST /things/{id}/actions/{action}`,
  for example `POST /api/shop/bills/{number}/actions/pay`. Repeating an action that is already done answers `409`
  with a code.

## 4. Responses and errors

- Every response, public **and internal**, uses the `ApiResponse` envelope: `{ "success", "data", "error" }`.
  Internal endpoints that return bare objects today change to it, and the Feign clients unwrap it in one place
  (`libs/common`).
- Errors: an HTTP status plus a stable `error.code` (`NOT_FOUND`, `VALIDATION_FAILED`, `INSUFFICIENT_BALANCE`, …).
  `400` invalid input, `401` not signed in, `403` not allowed, `404` not found, `409` the current state does not allow
  it, `503` a service it depends on is down.
- JSON fields are camelCase; enum values UPPER_SNAKE; times are ISO-8601 UTC; money is a decimal string or number with
  2 places plus a `currency` where it can vary.

## 5. Internal APIs

- Same rules as public ones, under `/internal/...`.
- Any call that changes data takes an idempotency key (`Idempotency-Key` header), so a retry never applies twice.
- Events between services: `POST /internal/events` with `{ "eventId", "type", "occurredAt", "data" }`.

## Applied (2026-12-20)

Every service follows §1–§4. Decisions made while applying them:

- **Decisions:** one body everywhere, `DecisionRequest` / `BulkDecisionRequest` in `libs/service-kit`
  (`com.healthplus.kit`). Bulk is `PUT /things/decisions` with `{ ids, decision, reason }`. A rejection that needs a
  reason answers `400 VALIDATION_FAILED` without one. Where only one answer is possible (a shop turns down a return
  request; it approves by taking the products back) the other answers `400` with a code (`APPROVE_BY_RETURN`).
- **Statuses the caller picks:** `PUT …/status` (shops, staff, users, issued CIDs, consignors, threads, questions,
  shoot requests, ads, the order print mark).
- **Actions:** `POST …/actions/{name}` for steps that are not a field: order steps, paying, packing, trashing and
  restoring, submitting, verifying stock moves (`/internal/stock/moves/actions/undo`), joining a role, Return to
  Operations, and the change gate (`POST /internal/changes/actions/apply` in every service that owns changes).
  An action on a whole list has no id: `POST /api/shop/orders/actions/print`, `POST …/notifications/actions/read-all`.
- **`PATCH` stays** only where it really is a partial update: a profile (`/api/users/me`, `/api/admin/users/{id}`)
  and a cart line (`/api/shop/store/cart/{id}`). Every single-field setter is `PUT …/{part}`.
- **Sign-in:** `POST /api/auth/accounts` (sign up), `POST /api/auth/sessions` (sign in),
  `POST /api/auth/sessions/actions/refresh|logout`, `PUT /api/auth/password`.
- **The envelope on internal answers** is added in one place: `InternalEnvelopeAdvice` (`libs/common`) wraps every
  `/internal/**` JSON answer, and `EnvelopeDecoder` unwraps it for every Feign client (a body without the envelope
  is still read, so a caller works against both). The gateway's shop-access check unwraps it itself.
- **`201` on every create** (2026-12-21): each public `POST` that makes something new (an order, a bill, a deposit,
  an address, a cart line, a bundle, a request, a message, a return request, a review, issued CIDs, …) answers
  `201 Created` with the envelope and the new thing. Actions (`POST …/actions/{name}`) and questions asked with
  `POST` (a quote, a count, a sign-in) still answer `200`. Both apps accept any `2xx`.
- **Staff permissions** (`libs/service-kit` `Rules`) follow the new paths; a specific rule comes before a broader
  one with the same method (`PUT /orders/delivery-fee` before `PUT /orders/*`).

### Not applied yet

- **§5 `Idempotency-Key`** on internal writes. Internal writes are already safe to repeat in their own way (an
  `eventId` per event, a `ref` per stock or wallet move, one bill per source), but not through one header.
- **§5 `POST /internal/events`.** Events still arrive at named endpoints (`/internal/orders/sync`,
  `/internal/order-effects`, `/internal/finance-events`, `/internal/shops/{id}/changed`, …), each with an `eventId`.
- **`GET /things/{id}/status`** as its own endpoint: a thing's status is read from the thing itself.
- **`204` on every delete.** Deletes answer `200` with the envelope. The Android app reads what most of them return
  (the cart after removing a line, the list after deleting a trash class, a team member or a role), so a bodiless
  `204` would need those screens to load the list again first.

## What changed (the plan)

- 26 status and decision endpoints move to §3 (`/decide`, `/approve`, `/reject`, `/confirm`, `PATCH …/status`).
- Single-field setters that use `PATCH` or `POST` (`/listings/{id}/price`, `/orders/print-status`, …) move to `PUT`.
- The internal endpoints that answer without the envelope get it.
- Android (243 Retrofit calls) and the admin website update with the backend in the same change. Each service moves
  over in one step: its endpoints, its clients, its tests, then docs/openapi.
