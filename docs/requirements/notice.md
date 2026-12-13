# Mobile app: Notice pages and page frame

Product requirements given on 2026-12-13. The app name is **HealthPlus**.

## Start and back

- **Home** is the bottom page after sign-in. At launch / sign-in the **Notice** page opens on top of it, unless "Don't show for a day" was ticked today; then the app opens on **Home**.
- Back (header or system) from Notice goes to **Home**; back from Home leaves the app.

## Notice page

- **Header** (blue): round back button `(<)` on the left, title **Notice** centred, **search icon** on the right. Tapping the icon turns the header into a search box (default Material text field, filters by title and body); back or the close button leaves search.
- **List**: full width, **no page padding and no gaps between notices** (thin dividers only). Important notices are listed first, then newest first.
- **Read / unread** is shown by the **text colour**: unread titles dark and bold, read titles grey. No background tint.
- **Badge**: a **triangle in the bottom-right corner** of each notice: red `!` = important (takes priority), blue `N` = unread. Read, non-important notices have none.
- **Refresh**: pull down at the top, or keep scrolling at the bottom of the list.
- Tapping a notice opens **Notice Detail**.
- Inputs and selects use the default Material styles (no custom padding).

## Notice Detail page

- Header: back button `(<)`, title **Notice Detail**, and plain **Previous `<` / Next `>`** icon buttons (no circle) on the right. Previous/Next follow the list order; disabled at the ends. Moving between notices replaces the page, so Back returns to the list.
- Opening a notice marks it read. The title carries the same corner badge.
- Everything else (bottom area, nav bar) is the same as the Notice page.

## Bottom area (pages after sign-in)

From top to bottom:

1. **Red notice panel** (soft red `#E57373`, every page): the first **unread** notice (important ones first), an **All notices** button and an **X** button.
   - Once that notice is **read**, it is no longer shown (the next unread notice takes its place, or the panel disappears).
   - Not affected by "Don't show for a day". **X** hides it until a **new notice is posted** (a notice with a higher id than any notice present when X was pressed).
2. **White strip** (**Notice page only**): the newest notice not in the red panel (tap opens it) and a **Don't show for a day** checkbox. No Close button.
   - Left unticked, the strip stays.
   - Ticking it hides the strip at once for the rest of the day (until local midnight); it shows again the next day, and the app opens on Home that day.
3. **Navigation bar** (white): Home, Orders, Suggestions, Products, Feedback.

- The nav bar **hides while scrolling** and **reappears when scrolling stops**.
- When neither the red panel nor the white strip is shown, the nav bar has a **shadow on its top edge**.

## Backend

`notice-service` (Kotlin, port 8084, database `healthplus_notices`), routed by the gateway:

| Method | Path | Who | |
|---|---|---|---|
| GET | `/api/notices` | signed-in users | Published notices (`publishedAt` ≤ now), newest first, max 100: `ApiResponse<List<{id, title, body, important, publishedAt}>>`. Cached in Redis (1 min TTL, evicted on every change). |
| GET | `/api/admin/notices?q=&page=&size=` | ADMIN, OPERATOR | All notices with `status` DRAFT / SCHEDULED / PUBLISHED |
| POST | `/api/admin/notices` | ADMIN, OPERATOR | Create `{title, body, important, publishedAt?}`; no `publishedAt` = draft, future = scheduled |
| PUT | `/api/admin/notices/{id}` | ADMIN, OPERATOR | Update |
| DELETE | `/api/admin/notices/{id}` | ADMIN, OPERATOR | Delete |

## Status

- Orders, Suggestions, Products and Feedback are placeholder pages until they are specified.
- The app caches notices and read state in Room. The **dev build** calls the real API and **falls back to built-in sample notices** when no backend answers (`android/app/src/dev/.../DevNoticeSource`); staging/prod use the API only.
- Read state and panel dismissals are per device (not sent to the backend).
- No admin-panel screen for notices yet.
