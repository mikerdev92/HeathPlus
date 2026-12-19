# API conventions (proposed: not applied yet)

One style for every HTTP API in the project: the public `/api/**` endpoints of every service, the `/internal/**`
endpoints services call on each other, and the Android app's and admin website's clients. Today the backend has
369 endpoints with several styles for the same kind of task (see "What changes" below).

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

## What changes

- 26 status and decision endpoints move to §3 (`/decide`, `/approve`, `/reject`, `/confirm`, `PATCH …/status`).
- Single-field setters that use `PATCH` or `POST` (`/listings/{id}/price`, `/orders/print-status`, …) move to `PUT`.
- The internal endpoints that answer without the envelope get it.
- Android (243 Retrofit calls) and the admin website update with the backend in the same change. Each service moves
  over in one step: its endpoints, its clients, its tests, then docs/openapi.
