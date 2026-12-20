# Mobile app: Home, white header and sidebar

Product requirements given on 2026-12-13. See also [notice.md](notice.md) for the shared bottom area.

## Header

- **Notice pages** keep the blue header (see notice.md).
- **Every other page** (Home, Orders, Suggestions, Products, Feedback, My Page, Settings) uses a **white header**: sidebar (menu) icon button on the left, then the page name.
- **Home** shows the **shop name** instead of the page name, and the **shop balance** on the right.

## Sidebar (left drawer, opened with the menu icon)

- Width: **two thirds of the screen**, square corners (no border radius). Menu items are compact full-width rows (44 dp, 16 dp side padding) with a **>** chevron at the right.
- **Top**: user info (avatar initial, name, CID · Net ID), a **My page** button (switches to the **Normal user** side, see [store.md](store.md)) and a **logout** icon button (asks for confirmation).
- **List**: Home, Products, Notices, Settings.
- **Products** opens a **bottom sheet** on top of the sidebar, which stays open behind it (at most two thirds of the screen height) with: Duplicate products, Approved listings, Under review, Photography, Lowest-price management, each with a count and >. The sheet has no drag handle or title. **Duplicate products** opens the Product duplication page; the other rows open the Products page for now (not specified yet).
- Back closes the sidebar when it is open. Sidebar pages open above Home, so Back returns to Home.

## Home page sections

Each chart section has a small **date range selector** at the far right of its title (Today, Last 7 days, This week, This month, Last 30 days). Today is plotted by hour, the others by day. Charts use smooth lines with a soft gradient fill and dashed grid lines.

Total rows show the title, a **"!" info icon** (tap → tooltip explaining the figure) and the total at the far right.

1. **Order status**
   - Checkboxes **Submit / Complete / Cancel** choose which lines the chart shows; **line chart** of orders.
   - **Submitted orders**, **Completed orders**, **Canceled orders**: total = **orders + products** at the right; below it, smaller and right-aligned, the Orders and Products counts.
   - **Delivery fees** (money), **Unpaid delivery** (a count of orders, not money), **Free delivery** (count of orders).
2. **Sales status**: **line chart** of sales; **Date period** (smaller text, one line); **Turnover** (流水, total sales) with the order count below, right-aligned.
3. **Shop info**: owner, phone, address, hours, rating; **Products** (current / permitted quantity and an in-use icon); **Stock status** (low stock, out of stock); **Visitors today** (wired network, mobile network).
4. **Product questions** ("Products ask"): users' messages. Each shows a **status** chip at the top left (Pending, Accepted, Discussing, Resolved), the **user's name, age and date/time**, then a two-line **summary**. Tapping one opens a **modal**: the dimmed backdrop covers the **whole screen** (header and bottom bar included); the card is **full width** and as tall as the main area. It shows the whole message. Tap the backdrop, X or Back to close.

## Product duplication page (Products sheet → Duplicate products)

The header has a **back arrow** instead of the sidebar button. It works like the Back key: it closes the header search, leaves the selected-products step, or leaves the page.

1. A notice in a very light blue box with a light blue border: once approved, the duplicated products can be put on sale soon.
2. **Confirm**: "Please confirm the following:"
   - The products are the same as the product being duplicated.
   - The price cannot be higher than the original product's price; it is set to the same price automatically.
   - If the inventory is not set, it is set to 1 automatically.
3. A checkbox: "I agree to the above."
4. Ticking it shows a **search box**, with example search words below it.
5. Once a search word is typed, the notice, confirmation and checkbox are hidden and the **product list** appears. A **search icon** appears at the right of the header.
6. After the first submitted search (keyboard Search key), the page's own search box goes away. The header search icon turns the header into a search field (back arrow closes it).
7. Each product row: **picture** on the left with a **small checkbox at its top-left**; on the right the **name** and a two-line **description summary**, then the **product number**, then the **price** in colour (red).
8. When at least one product is ticked, a **Done (n)** button appears at the bottom of the screen. Bottom buttons are **black and compact** (40 dp, little padding).
   - Done opens the **selected products** step: the search icon and search bar are gone. Each product shows its picture, name, number, price range, number of options and total inventory, with two small buttons below it: **Price & Inventory** and **Delete**.
   - **Price & Inventory** opens the shared main-area modal (the same one as the Home message view). At the top: "Price & Inventory setting", the product name and the rules (price can't be higher than the original; remove the options you don't sell). It lists the product's **options** (same product in other colours, sizes, etc.): the picture on the left with the option (e.g. "Blue · M") below it; the **price** field and the **inventory** field below it; a **remove** icon button at the right, centred. Each price can't exceed that option's original price (empty means the original); empty inventory means 1. **Cancel** and **Confirm** at the bottom; Confirm is disabled while a price is invalid or no option is left.
   - **Delete** first asks in a centred confirmation pop-up (a trash icon in a red circle, "Delete this product from the list?" with the product name, then Cancel and Delete). Confirming removes the product; with none left, the page goes back to the search. Back also returns to the search.
   - **Duplicate items (n)** sits at the bottom. It sends the products, with the options, prices and inventory kept, to shops-service (`POST /api/shop/duplicates`); they are created as this shop's products **under review**, and the page returns to the search. A refusal (e.g. a price above the original) is shown as a toast and nothing is cleared.
9. **Pagination**: lists of products are split into pages of 10 with a numbered page bar (‹ 1 2 3 ›) below the list. Every page that lists products should use it (`ui/common/Pagination.kt`).

Search runs over other shops' products on sale that allow duplication (`GET /api/shop/catalogue`, paged by the server, saved for offline viewing). Products without a photo show a coloured placeholder icon for their kind.

## Approved listings page (Products tab; also Products sheet → Approved listings)

- It is the **Products** bottom tab; the sheet's Approved listings row opens that tab.
- Header: sidebar button, title, and at the right a **reload** icon (spinner while reloading) and a **search** icon (turns the header into a search field).
- **Status tabs**: All (everything except Trash), Selling, Banned (sales banned), Trash — each with its count.
- **Product type tabs** below (scroll sideways): All types, Vitamins, Devices, Masks, Personal care, Medicine.
- **Sort** button at the left: opens a bottom sheet with Latest, Sales, Price, Inventory. Picking Price or Inventory again flips high→low / low→high. The button shows the current order.
- **Filter** button at the right: opens a **right sidebar** with checkboxes Only out of stock, No inventory, No price, and **Reset** / **Filter** at the bottom. A listing shows when it matches any ticked box. The button turns blue with a dot while a filter is on.
- Each product: picture on the left with its **status** below; on the right the name, a description summary, then **No.**, **Inventory ID**, **Inventory** (count, "Out of stock" or "No inventory") and **Price** (or "No price"). Below, one row of equal low buttons: **Price**, **Inventory**, **Trash** icon, **History** icon.
  - Tapping the listing (outside its buttons) opens **Product Edit** (below).
  - **Banned** listings show a red "!" after the product number; tapping it shows the ban reason in a tooltip.
  - Trash asks in the confirmation pop-up, then moves the product to Trash.
  - In the **Trash** tab the trash icon is replaced by two text buttons: **Delete** (removes the listing for good) and **Restore** (back to Selling). Each asks in a confirmation pop-up first.
  - When the product has several options (colour, size…), the Price and Inventory modals list every option with its picture (colour dot) and name, each with its own Price / Inventory input. The Inventory modal also shows the total and takes one Reason. The listing then shows the lowest option price and the total inventory.
  - **Price** and **Inventory** open the dimmed modal. At the top, centred: the **product number**, with the **name** and a short **description summary** below. 
    - Price modal: only the **Price** input below that, then **Cancel** / **OK**.
    - Inventory modal: the picture (status below it) with Inventory ID beside it, **Inventory** (count) and **Reason** inputs; OK stays disabled until a reason is entered.
  - **History** opens a bottom sheet with two buttons, **Inventory history** and **Price change history**. Each opens a full **history page** (no bottom navigation bar):
    - Header: back arrow, the **product number**, search icon at the right (searches notes and amounts).
    - Two buttons: **period** at the left (All time, Today, This week, This month, Last 30 days) and **reason** at the right (All reasons, Request, Product add, Cancel, Inventory upgrade, Summation, Error). Each opens a bottom sheet to pick from.
    - The list, newest first: reason chip, date/time and note; at the right the change and "before → after".
    - Footer with three figures, each label with its count below. Inventory: **Inbound/Return** (units in from Product add and Cancel), **Sale** (units out by Request), **Current inventory**. Price: **Price rises**, **Price drops**, **Current price**. The footer covers the chosen period whatever the reason filter.
    - Changes made in the Price / Inventory modals are added to the history (as Request / Inventory upgrade).
- Pagination below the list (10 per page). Data comes from shops-service (`ProductRepository`): price, inventory, options and Trash changes are saved on the server and recorded in the listing's history; the last page loaded is kept for offline viewing.
- Open question: the user's sort list said "Self-contradiction"; it is shown as **Sales** until confirmed.

## Product Edit page (tap an approved listing)

- No bottom navigation bar. Header: back arrow, **Product Edit**, **Preview** (eye) icon at the right. Preview shows the listing as buyers would see it with the unsaved values.
- 1. **Price approval**: Currency (USD / RMB), Price No., Approval No., Approval date (date picker, clearable).
- 2. **Product**: Product No. and Inventory ID (read-only), Price (positive number, currency symbol shown), Inventory (empty → set to 1, with that note below).
- 3. **Additional product info**: free text, up to 500 characters with a counter.
- 4. **Sales settings**: Recommend product (switch), Don't allow duplication (switch), Collateral date (date picker), Min. purchase (whole number ≥ 1, empty → 1), Search words.
- **Cancel** / **Save** at the bottom. Save is disabled while a field is invalid; leaving with unsaved changes asks first. Price / inventory changes go into their histories. Saved to shops-service.
- Open question: what "Collateral date" means for the shop (shown as an optional date).

## Search headers

The search field in a header has no box or padding of its own; it takes the header's colour (blue on Notice, white elsewhere).

## Other pages

- **My Page**: the user's registration details from `GET /api/users/me` (user-service).
- **Settings**: app language; app version.

## Icons

- All app icons come from **Tabler Icons** (thin line style, MIT licence), converted from the `@tabler/icons` SVGs to vector drawables (`res/drawable/ic_tb_*.xml`), matching the line-icon look the user showed from IconScout. IconScout itself blocks automated access.

## Status

- Shop name, balance, order and sales charts, shop info and product questions come from shops-service (`HomeRepository`), saved for offline viewing.
- The **Feedback** tab (bottom navigation) is the Product feedback page, like the Orders tab is the Order list.
- The sidebar list scrolls when its items do not fit the screen.
- **Employee management** (sidebar item, after Feedback; opens the page directly, no bottom sheet): white header (sidebar button, page name), then the nav bar **Employee list / Deliverer list / Role set**.
  - Employee list and Deliverer list: under the nav bar the count and the **Filter** button (right side panel; Reset / Filter). Each card has **Edit** and **Delete** text buttons at the bottom right; Delete asks first. Edit opens a modal (see below).
  - **Employee list** card: **Name (username)** and the **role**, the **status badge** (Active / Inactive / Disabled) at the top right; then **Last joined** (last sign-in time) and **Join device**. Filter panel (right side): **Staff search** (name or username), **Staff role** (bottom sheet, all roles), **Joining device** (bottom sheet: Fixed network / Mobile network / Phone browser), **Show only banned employees** checkbox. The card's Join device shows the network type with the device model under it; the Disabled status is shown as **Banned**.
  - **Deliverer list** card: **Name (username)**, role and status badge (Banned for switched-off accounts), **Phone** (every number), **Delivery counts**, **Feedback score**, **Join device**. Same **Reset password**, **Edit** (Role + Phone numbers) and **+ → Add deliverer** (User ID, Role, Password, Confirm, Phone numbers) modals as the Employee list. Filter panel: **Deliverer search** (name, username or phone), **Deliverer role**, **Joining device**, **Feedback score** (4.5 / 4.0 / 3.5 and above), **Show only banned deliverers**. Built-in **Deliverer** role (order progress/details, start and complete delivery, order shipping, shipping history). User IDs are unique across employees and deliverers.
  - Employee list and Deliverer list also have a round blue **+** button at the bottom right. Employee list: opens the **Add employee** modal — **User ID** (3–32 letters, numbers, . _ -; unique), **Role**, **Password**, **Confirm**, **Phone number**. Deliverer list: opens **Add deliverer** (same fields).
  - Employee cards: **Reset password** text button next to Edit / Delete → modal: at the top whose password is being changed ("Changing the password of Name (username)"), then **Password** and **Confirm** (at least 8 characters, must match).
  - Employee **Edit** → modal: **Role** (tap → bottom sheet listing every role with Default tag, employee count and the areas it can access), then **Phone number**; the **+** inside the first number field adds another field (up to 5; added ones have ×). Phone numbers: 11 digits starting with 199 or 197 (same rule as registration).
  - Passwords are not stored on the device; the server keeps them hashed.
  - **Role set**: at the top a note that each employee can only open the pages their role allows, and the **Add role** text button; then one card per role (built-in roles first, marked Default) with its employee count and the areas it can access.
  - **Add role** page: header with **Back** (no sidebar, no bottom navigation bar). **Role name** at the top, then the areas **Regarding Order / Delivery / Products / Storage / Service / Financial / Ad / Employee / Files / Site / Analyze / Consignment / History**; tapping one opens its **checkboxes** (Select all, then each permission) and the row shows "x of y" ticked. Once at least one permission is ticked, the **Add** button shows at the bottom of the screen. Empty or duplicate names show an error; Back with input asks before discarding.
  - Data from shops-service (`android/.../data/employee/EmployeeRepository.kt`); lists are cached for offline viewing, and duplicate user IDs / role names and roles still in use are refused by the server.
- **Suggestion Box** (sidebar item after Employee management, mailbox icon): opens a **bottom sheet** over the sidebar with **Users ↔ Company**, **Company ↔ Administration Department**, **Petition / Proposal / Special Opinion Box** (one row: Petition / Proposal and the Special Opinion Box are the same page). All three are **the same page** (header with the item name; "Coming soon" until specified). **Users ↔ Company is the bottom navigation's Suggestions tab** (the tab is selected there), like Product feedback is the Feedback tab; the other two open the page above Home.
  - **Loading (all three boxes)**: no real-time chat or live updates. Lists: pull down at the top, keep dragging past the last card, or tap reload to check for new messages ("N new messages" / "No new messages"). Chat: the latest 15 messages show first; pull down at the top for 15 earlier ones ("Pull down to load earlier messages" / "Start of the conversation"); pull up at the bottom to check for new messages (spinner, then "No new messages" if none). Our own sent messages appear at once.
  - **Users ↔ Company** (the Suggestions tab, so the bottom navigation bar stays with Suggestions selected): the **same page and chat page as Company ↔ Administration Department** below, with conversations between customers and our shop (the other side is "User" in the filter; a customer's name shows on the card and above their messages). Differences from the admin page: the nav bar is **All / Waiting / Discussing / Measures needed / Solved / Completed** (scrolls sideways when it does not fit; the selected tab is kept in view). **Every message is approved by the Administration Department**: a message (ours or the user's, including a new conversation's first message) goes to the department first and reaches the other side only once approved; meanwhile only its sender sees it. On the chat page a note at the top says so, and our waiting messages are pale blue with "Waiting for approval" (orange, clock) before the time; a toast confirms "Sent to the Administration Department for approval". Waiting (orange badge) = a message is waiting for approval; sending makes the conversation Waiting. Measures needed (red badge) = the shop has to act on it; it stays so when we send. (Approval itself happens on the admin panel's message queue.) In Company ↔ Administration Department everyone sends freely, delivered at once. Other differences to be given later.
  - **Petition / Proposal / Special Opinion Box** (its own page): the same page and chat page as Users ↔ Company, with users' petitions, proposals and special opinions; every message is approved by the Administration Department first in the same way (note, "Waiting for approval" on our messages). Differences: the nav bar is **All / Discussing / Solved / Completed** (no Waiting / Measures needed), so sending makes the conversation Discussing.
  - **Company ↔ Administration Department** (its own page): header with the sidebar button, page name, **search** (title, content or sender) and **reload** (spinner while reloading). Nav bar **All / Discussing / Solved / Completed** with counts; under it the number of conversations and the **Filter** button at the right (right side panel: Last message from — Anyone / Our shop / Administration Department; Last message date start–end; Reset / Filter). Each card: **status badge** top left, **last message sender**, **date and time**; below the **content summary** (two lines). Tapping a card opens its **chat page**. Round blue **phone** button at the bottom right: a **New conversation** modal (Purpose, Content; both required); Submit starts a Discussing conversation with the content as the first message and opens its chat.
  - **Chat page** (admin conversation): blue header with Back and the conversation's purpose; no sidebar or bottom navigation bar. Chat history oldest first: the administration department on the left (white bubble, sender name in blue above), our side on the right (blue bubble; the signed-in user is "Me"); the date and time under every message. Bottom: message box (up to 500 characters, up to 4 lines) and Send (grey until something is typed). A **Completed** conversation shows "This conversation is completed. You can no longer send messages." instead of the box. Sending in a Solved conversation sets it back to Discussing. Data from shops-service (`android/.../data/suggestion/ThreadRepository.kt`); lists and each chat's latest messages are cached for offline viewing.
- **Product feedback** (sidebar → Feedback sheet → Product feedback): **view only** — users' reviews; nothing is created, edited or replied to here.
  - Header: sidebar button, page name, **reload** at the far right (a spinner while it reloads).
  - Nav bar: **All / Approved / Under review / Rejected**, each with its count below the name.
  - Under the nav bar: **average feedback score** (number, stars, review count) of the tab and filter shown, and the **Filter** button at the right (blue with a dot while a filter is in use).
  - Filter opens the **right side panel**: Search box (product name / number / message) → **Score** select (bottom sheet: All, 5–1) → **Product type** select (bottom sheet: all product types) → **Reviewer** search box → **Start / End date** → **Reset** and **Filter** buttons at the bottom. The filters in use show above the list with Clear.
  - Each review card: **user avatar** (top left), **user name** and **date**; at the right the **score as stars** and the review status; then **Product No.**, **Product name**, **Paid price**, then the **feedback text** (three lines, Read more), photo count, and the reason for rejected reviews. Tapping a card shows the whole review (Close). 20 a page.
  - Data from shops-service (`android/.../data/feedback/FeedbackRepository.kt`); pages are cached for offline viewing. **Company feedback** (sidebar → Feedback → Company feedback) is the same page over the company reviews (`source=COMPANY`), except:
    - Under the nav bar: on **one line**, numbers only with short labels: **Credit** (the shop's credit score, mean of the three, out of 5), **Explain** (product explanation), **Price**, **Delivery**; Filter at the right.
    - Each card: **avatar** top left with the **date and time** at the right (status below it); then **Name**, **Order No.**, **Product explanation**, **Price** and **Delivery** scores as stars, then the feedback text.
    - The filter panel has only Search (Order No. or message), Reviewer and Start / End date — **no Score or Product type**.

## Management Information Settings (sidebar, below Suggestion Box)

One page (sidebar stays; white header with the menu button). From the top, each in a white card:
- **Main product types**: chips two per line (Vitamins, Devices, Masks, Personal care, Medicine, plus the shop's own types); tap to select, at least one. **+ Add type** opens a modal (name up to 20 characters, not already in the list, up to 10 own types); the new type is selected. The shop's own types have × to remove them (asks first).
- **Currency type**: radio buttons **Only RMB / Only USD / RMB and USD**, shown only (the platform sets it; disabled), with "Company can't change the currency setting."
- **Contact number**: + inside the first box adds a number (up to 5), × removes one; numbers are 199/197 mobiles like the rest of the app; "This number is shown on the order page."
- **Order status**: check boxes Submitted, Accepted, Awaiting packaging, Delivering, Completed, Canceled.
- **Pay method**: check boxes PayPal, Payoneer, WeChat Pay, Alipay, Bank card, Cash on delivery; at least one.
- **Max inventory value**: amount in the shop currency (¥), greater than 0.
- **Switches** (title and explanation): price discussion via the Suggestions page; exceeding delivery capacity (customers see "Deliverers are limited, so delivery may be delayed."); manage all products via Storage; manage returns (a delivery cancelled because the product was edited does not change stock at once, it changes through the return process).
- **Save** fixed at the bottom: grey until something changes; errors show above it; "Settings saved" toast. Back with unsaved changes asks to discard.
From shops-service (`GET/PUT /api/shop/management-info`, `ManagementInfoRepository`); saved for offline viewing, saving needs the network and shows the server's reason when refused.

## Score history (sidebar, below Management Information Settings)

Every change of the shop's score, newest first. Top (white): **start ~ end date** pickers at the left (last 30 days at first; a start after the end moves the end, and the other way round) and a **Reload** text button at the right ("Loading…" while it runs); below, a **search box** (product or order number). Then the number of changes, and one row per change: the **reason** (Order / Good review / Return / Cancelled by shop · product · order number) with the **order price** at the right (refunds negative, red); below, the **date and time** with the **change** (+ green / − red) and the **cumulative score** at the right. From shops-service (`GET /api/shop/score`, every page of the chosen dates, saved for offline viewing); the search runs on the phone.

## FAQ (sidebar, below Score history)

Both FAQ pages: **blue header with Back** (no sidebar button), **no bottom navigation bar**.
- **FAQ type list**: cards like the Role set list — icon, type name, number of questions and the first two questions; types: Orders, Delivery, Products, Storage and inventory, Payments and settlement, Advertising, Employees and roles, Suggestion Box, Account and security. Tapping a card opens that type's FAQ page.
- **FAQ page** (one type): header shows the type name; search box (question or answer); one card per question (Q), tap to open its answer (A) and tap again to close. Under each answer a **"Go to <page>"** button opens the page the question is about (e.g. Orders, Delivery method, Shop wallet, Employee management, Management Information Settings, Settings). The page opens on top of the FAQ page, so Back returns to the question.
Content from shops-service (`GET /api/shop/faq`, edited by admins through `/api/admin/faq`), saved for offline viewing.
