# Mobile app: Normal user role (the store)

Product requirements given on 2026-12-15 and 2026-12-16.

HealthPlus is a shop store. **Every app user has the Normal user role**: they join, browse, order and buy what
they need, but cannot change other users, add or edit products, or manage a shop. A user who also **owns a shop**
(`shops.owner_user_id`) has a second side: the shop pages (Home dashboard, Orders, Products, …).

## Which side the app opens on

- A user **without a shop** only ever sees the store side. There is no way to reach the shop pages.
- A **shop owner** opens on the shop side (as before). The shop sidebar's **My page** button switches to the store
  side (My page tab). The store sidebar shows a blue **To my Shop** button below the user info, which switches back.
  The choice is remembered until sign-out.
- After sign-in the app asks `GET /api/shop/store/me` (`hasShop`) under the splash screen before the first page.
- The store side never calls the shop endpoints, because those create a shop for the caller.

## Store side layout

- **Bottom tabs**: Home, Categories, Cart (red count badge), Orders, Me.
- **Sidebar**: user info with the **Normal user** chip and logout; **To my Shop** (shop owners only); Home,
  Categories, Shopping cart, My orders, Favorites, Addresses (each with its count), My page, Profile, Notices, Settings.
- The notice strip and panel are the same as on the shop side (see notice.md).

## Pages

- **Home**: search, category chips, sort (Latest, Best selling, Price ↑/↓), product count, 2-column grid with
  paging. Only listings on sale, with a price, in active shops.
- **Categories**: one row per product kind and All products.
- **Product**: picture, price (of the chosen option), sales, rating, shop; options with their own price and stock;
  quantity (minimum order respected); description; latest reviews (names masked). Footer: favourite, cart, Add to
  cart, Buy now. Out of stock or the user's **own shop**: no buying.
- **Cart**: lines by shop, tick / untick, All, quantity stepper, remove (asks); unavailable lines greyed; total and
  **Checkout (n)**. At most 50 lines.
- **Checkout**: address (tap → choose or add), the lines by shop with delivery fee, delivery (Express, Same day,
  Pick up), payment (WeChat Pay, Alipay, Bank card, Cash on delivery), note (500 characters), total. **Place order**
  makes **one order per shop** and takes the stock. Online payment then asks **Pay ¥x now?**: Pay, or Pay later
  (the orders wait in To pay). Payment is simulated until a payment provider is connected.
- **My orders**: All, To pay, To ship, To receive, To review, Completed, Canceled (counts on the waiting tabs). Each
  card has the actions its state allows: **Pay**, **Cancel order** (until the shop accepts; a paid order is
  refunded), **Confirm receipt**, **Review** (overall, description, value, delivery stars and text; one review per
  order, sent to moderation).
- **Order details**: state with a hint, address, products and amounts, number / dates / payment / delivery, history.
- **Favorites**: saved products; the heart removes.
- **Addresses**: up to 20; recipient, mobile (11 digits starting with 199 or 197), address, building; one default
  (the first is the default). From checkout a tap chooses the address.
- **My page** (Me tab): profile card (tap → My profile) with favourites / cart / addresses counts, My orders by
  state with counts, My services, an ad banner (home health devices → Devices) and Popular products (the 4 best sellers).

## State mapping (buyer tab ← order status)

| Buyer tab  | Order                                                    |
|------------|----------------------------------------------------------|
| To pay     | NOT_PROCESSED, not paid, online payment                  |
| To ship    | paid or cash on delivery, not yet shipped (incl. ACCEPTED) |
| To receive | PROGRESSING, not arrived                                 |
| To review  | arrived, not reviewed                                    |
| Completed  | arrived and reviewed                                     |
| Canceled   | CANCELED                                                 |
