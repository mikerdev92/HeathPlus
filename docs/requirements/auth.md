# Mobile app: registration and sign-in

Product requirements given on 2026-12-13, in addition to [Details/requirement.docx](../../Details/requirement.docx).

## Branding

- The app name is **HealthPlus**. The launcher icon is the store icon (awning, cart, green cross) on a **white background**.
- The launch (splash) screen shows the icon centred on **white**, with the app name at the **bottom**.

## Registration fields

| Field | Rule (app and backend) |
|---|---|
| CID | Required. **Issued by HealthPLUS; users cannot create one.** Letters and digits, up to 32. Stored upper-case. |
| Mobile number | Required. **11 digits starting with `199` or `197`** (`^(199\|197)\d{8}$`). |
| Name | Required, up to 100 characters. |
| Gender | Required: `MALE` or `FEMALE`. |
| Birthday | Required, before today (ISO `yyyy-MM-dd`). |
| Job | Required, up to 100 characters. |
| Net ID | Required, 3–32 letters, digits, `.`, `_`, `-`. Unique (case-insensitive). |
| Password | Required, 8–128 characters. |
| Password confirm | Must equal Password. |

## Rules

- **CIDs are pre-issued.** Admins issue them with `POST /api/admin/cids` (`{"cids": [...]}`) and list them with `GET /api/admin/cids` (user-service, `issued_cids` table). Registration fails with `CID_NOT_ISSUED` for an unknown CID.
- **One account per CID.** A second registration with the same CID fails with `CID_ALREADY_REGISTERED`. A taken Net ID fails with `NET_ID_TAKEN`.
- **Sign-in uses CID + Net ID + Password.** All three must belong to the same account, otherwise `INVALID_CREDENTIALS` (401). Admin-panel staff still sign in with email + password.
- Registering signs the user in immediately.

## Where it lives

| Layer | Files |
|---|---|
| Shared formats | `backend/libs/common/.../validation/Patterns.java`, mirrored in `android/.../domain/Registration.kt` |
| auth-service | `AuthController` (`/api/auth/register`, `/api/auth/login`), `AuthService`, `credentials.cid` / `credentials.net_id` |
| user-service | `IssuedCid`, `IssuedCidService`, profile fields on `UserProfile`, `/api/admin/cids` |
| Android | `ui/login`, `ui/register`, `ui/splash`, `domain/Registration.kt` (validator) |

Local dev seeds CIDs `DEV0000001`–`DEV0000020` (`user-service/.../db/dev-seed`, dev profile only).

## Open questions

- Real CID format (length, digits only?). The current rule accepts 1–32 letters/digits.
- Gender options beyond Male/Female.
- Password strength rules beyond 8 characters.
