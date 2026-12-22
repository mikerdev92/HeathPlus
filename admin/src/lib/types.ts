/** Shapes returned by the HealthPLUS APIs (see /swagger-ui on each service). Instants are ISO-8601 strings. */

export type PageResult<T> = { items: T[]; total: number; page: number; size: number };
export type Counts = Record<string, number>;
export type BulkResult = { succeeded: number[]; failed: Record<string, string> };

// ---- Users (user-service) ----
export type UserStatus = "ACTIVE" | "DISABLED";
export type User = {
  id: number;
  email: string | null;
  cid: string | null;
  netId: string | null;
  displayName: string;
  mobile: string | null;
  gender: "MALE" | "FEMALE" | null;
  birthday: string | null;
  job: string | null;
  locale: string;
  status: UserStatus;
  createdAt: string;
};
/** Admin-website access of an account (auth-service). ADMIN includes everything OPERATOR may do. */
export type AccessLevel = "NONE" | "OPERATOR" | "ADMIN";
export type Access = { userId: number; email: string | null; cid: string | null; netId: string | null; level: AccessLevel; enabled: boolean };
/** A new staff account that signs in to this website with email + password. */
export type NewStaffAccount = { email: string; displayName: string; password: string; level: Exclude<AccessLevel, "NONE">; locale: "en" | "zh-CN" };
/** Admin edit of a user: omitted fields keep their value; an empty job clears it. netId: app users only. */
export type UserUpdate = {
  displayName?: string;
  mobile?: string;
  gender?: "MALE" | "FEMALE";
  birthday?: string;
  job?: string;
  locale?: string;
  netId?: string;
};
/** A user's shop ("company"): the shop they own (userId set) or one whose staff uses their Net ID (netId set). */
export type UserShopLink = {
  userId: number | null;
  netId: string | null;
  shopId: number;
  shopName: string;
  shopStatus: string;
  kind: "OWNER" | "STAFF";
  staffKind: "EMPLOYEE" | "DELIVERER" | null;
  roleName: string | null;
  staffStatus: "ACTIVE" | "INACTIVE" | "DISABLED" | null;
  /** Set for a built-in role: its name is shown translated. */
  builtinRole: "MANAGER" | "PHARMACIST" | "CASHIER" | "WAREHOUSE" | "CUSTOMER_SERVICE" | "DELIVERER" | null;
};
export type ShopPeople = { shopId: number; ownerUserId: number; staffNetIds: string[] };
export type CidStatus = "AVAILABLE" | "REGISTERED" | "REVOKED";
export type IssuedCid = { cid: string; status: CidStatus; issuedAt: string; registeredAt: string | null; userId: number | null };

// ---- Notices (notice-service) ----
export type Notice = {
  id: number;
  title: string;
  body: string;
  important: boolean;
  publishedAt: string | null;
  status: string;
  createdAt: string;
  updatedAt: string;
};
export type NoticeRequest = { title: string; body: string; important: boolean; publishedAt: string | null };

// ---- Commerce (shops-service) ----
export type DateRange =
  | "TODAY"
  | "YESTERDAY"
  | "LAST_7_DAYS"
  | "THIS_WEEK"
  | "THIS_MONTH"
  | "LAST_30_DAYS"
  | "LAST_90_DAYS"
  | "THIS_YEAR"
  | "LAST_YEAR"
  | "CUSTOM";
/** A preset range, or CUSTOM with from / to dates (YYYY-MM-DD, inclusive). */
export type RangeQuery = { range: DateRange; from?: string; to?: string };
export type ShopStatus = "ACTIVE" | "SUSPENDED" | "CLOSED";
export type ProductKind = "VITAMIN" | "DEVICE" | "MASK" | "CARE" | "MEDICINE";
export type ListingStatus = "SELLING" | "BANNED" | "TRASH";
export type ReviewStatus = "DRAFT" | "UPDATING" | "REVIEWING" | "REJECTED" | "TRASH";
export type OrderStatus = "NOT_PROCESSED" | "PAID" | "ACCEPTED" | "PROGRESSING" | "REQUEST" | "CANCELED";
export type FeedbackStatus = "APPROVED" | "UNDER_REVIEW" | "REJECTED";
export type FeedbackSource = "PRODUCT" | "COMPANY";
export type ThreadChannel = "USERS" | "ADMIN" | "PETITION";
export type ThreadStatus = "WAITING" | "DISCUSSING" | "MEASURES" | "SOLVED" | "COMPLETED";
export type MessageReview = "PENDING" | "APPROVED" | "REJECTED";

export type OrderChartPoint = { label: string; submitted: number; completed: number; canceled: number };
export type OrderTotals = { orders: number; products: number };
export type OrderStats = {
  range: DateRange;
  periodStart: string;
  periodEnd: string;
  points: OrderChartPoint[];
  submitted: OrderTotals;
  completed: OrderTotals;
  canceled: OrderTotals;
  deliveryFee: number;
};
export type SalesStats = { range: DateRange; periodStart: string; periodEnd: string; points: { label: string; amount: number }[]; turnover: number; orders: number };
export type TopShop = { shopId: number; name: string; orders: number; turnover: number };
export type NamedCount = { name: string; value: number };
export type CountDelta = { current: number; previous: number; change: number; changePct: number | null };
export type MoneyDelta = { current: number; previous: number; change: number; changePct: number | null };
export type ProductPerf = { id: number; name: string; kind: string; sales: number; revenue: number; stock: number };
export type ProductMetrics = {
  total: number;
  active: number;
  inactive: number;
  outOfStock: number;
  byKind: NamedCount[];
  byListing: Counts;
  bestSellers: ProductPerf[];
};
export type ShopMetrics = {
  total: number;
  active: number;
  suspended: number;
  closed: number;
  revenue: number;
  newInPeriod: number;
  withOrders: number;
};
export type UserMetrics = {
  total: number;
  active: number;
  inactive: number;
  newInPeriod: number;
  buyers: number;
  shopOwners: number;
  staff: number;
};
export type SalesMetrics = {
  orders: number;
  revenue: number;
  deliveryFees: number;
  shippingCosts: number;
  cogs: number;
  profit: number;
  avgOrder: number;
  items: number;
};
export type PriceMetrics = {
  listed: number;
  withMinPrice: number;
  avgPrice: number;
  avgMinPrice: number;
  discounted: number;
  changesInPeriod: number;
  promotionalOrders: number;
};
export type VisitorMetrics = {
  total: number;
  wired: number;
  mobile: number;
  productViews: number;
  shopsWithTraffic: number;
  productsViewed: number;
};
export type AddressMetrics = {
  shops: number;
  orders: number;
  buyerAddresses: number;
  byCountry: NamedCount[];
  byProvince: NamedCount[];
  byCity: NamedCount[];
};
export type DeliveryMetrics = {
  total: number;
  pending: number;
  processing: number;
  delivered: number;
  delayed: number;
  failed: number;
  returned: number;
};
export type PeriodComparison = {
  currentStart: string;
  currentEnd: string;
  previousStart: string;
  previousEnd: string;
  revenue: MoneyDelta;
  orders: CountDelta;
  completed: CountDelta;
  canceled: CountDelta;
  users: CountDelta;
  visitors: CountDelta;
  productsSold: CountDelta;
  newShops: CountDelta;
};
export type DualChartPoint = { label: string; current: number; previous: number };
export type StackedPoint = { label: string; values: Record<string, number> };
export type DashboardCharts = {
  salesVsPrevious: DualChartPoint[];
  visitorsOverTime: DualChartPoint[];
  usersOverTime: NamedCount[];
  stackedOrders: StackedPoint[];
  orderStatus: NamedCount[];
  deliveryStatus: NamedCount[];
  productKinds: NamedCount[];
  userTypes: NamedCount[];
  salesByKind: NamedCount[];
  shopStatus: NamedCount[];
};
export type PlatformDashboard = {
  shops: Counts;
  orders: Counts;
  listings: Counts;
  submissions: Counts;
  reviews: Counts;
  pendingMessages: number;
  pendingChanges?: number;
  orderStats: OrderStats;
  salesStats: SalesStats;
  topShops: TopShop[];
  generatedAt: string;
  /** Set when the dashboard is narrowed to one shop. */
  shop?: { id: number; name: string; status: ShopStatus } | null;
  /** What one chart point covers. */
  granularity: "HOUR" | "DAY" | "MONTH";
  products?: ProductMetrics | null;
  shopMetrics?: ShopMetrics | null;
  users?: UserMetrics | null;
  sales?: SalesMetrics | null;
  prices?: PriceMetrics | null;
  visitors?: VisitorMetrics | null;
  addresses?: AddressMetrics | null;
  deliveries?: DeliveryMetrics | null;
  comparison?: PeriodComparison | null;
  charts?: DashboardCharts | null;
};
export type DashboardQuery = RangeQuery & {
  shopId?: number | null;
  country?: string;
  province?: string;
  city?: string;
  district?: string;
  productId?: number | null;
  kind?: ProductKind;
  orderStatus?: OrderStatus;
  deliveryStatus?: string;
  userType?: string;
};

export type ShopStatsSort = "TURNOVER" | "SUBMITTED" | "COMPLETED" | "CANCELED" | "CANCEL_RATE" | "AVG_ORDER" | "ITEMS" | "DELIVERY_FEES" | "NAME";
export type ShopStatsRow = {
  shopId: number;
  name: string;
  status: ShopStatus;
  submitted: number;
  items: number;
  completed: number;
  canceled: number;
  cancelRate: number;
  turnover: number;
  avgOrder: number;
  deliveryFees: number;
};
export type ShopStatsTotals = {
  shops: number;
  activeShops: number;
  submitted: number;
  items: number;
  completed: number;
  canceled: number;
  turnover: number;
  deliveryFees: number;
};
export type ShopStatsPage = {
  items: ShopStatsRow[];
  total: number;
  page: number;
  size: number;
  totals: ShopStatsTotals;
  periodStart: string;
  periodEnd: string;
};

export type Shop = {
  id: number;
  ownerUserId: number;
  name: string;
  ownerName: string;
  phone: string;
  address: string;
  country?: string;
  province?: string | null;
  city?: string | null;
  district?: string | null;
  hours: string;
  rating: number;
  balance: number;
  productsPermitted: number;
  status: ShopStatus;
  createdAt: string;
  updatedAt: string;
  /** Set while the shop is stopped for orders not accepted in time; it returns to operations itself. */
  operationStoppedAt?: string | null;
  operationStopOrders?: number | null;
};
export type ShopUpdate = Pick<Shop, "name" | "ownerName" | "phone" | "address" | "hours" | "productsPermitted"> & {
  country?: string;
  province?: string | null;
  city?: string | null;
  district?: string | null;
};

export type Variant = { id: number; spec: string; swatch: number | null; price: number | null; stock: number | null; inventoryId?: string };
export type Product = {
  id: number;
  shopId: number;
  number: string;
  name: string;
  description: string;
  kind: ProductKind;
  imageUrl: string | null;
  inventoryId: string;
  listingStatus: ListingStatus | null;
  reviewStatus: ReviewStatus | null;
  price: number | null;
  minPrice: number | null;
  stock: number | null;
  sales: number;
  currency: "RMB" | "USD";
  submittedAt: string;
  approvedAt: string | null;
  banReason: string | null;
  rejectReason: string | null;
  scheduledShipment: boolean;
  variants: Variant[];
};
export type TabbedPage<T> = { page: PageResult<T>; counts: Counts };

export type OrderItem = {
  id: number;
  productId: number | null;
  productNo: string;
  name: string;
  kind: ProductKind;
  inventoryId: string;
  quantity: number;
  unitPrice: number;
  price: number;
  preferential: boolean;
};
export type OrderEvent = { type: string; at: string; note: string | null };
export type Order = {
  id: number;
  shopId: number;
  number: string;
  status: OrderStatus;
  badges: string[];
  createdAt: string;
  updatedAt: string;
  acceptedAt: string | null;
  deliveryRequestAt: string;
  arrivedAt: string | null;
  canceledAt: string | null;
  reason: string | null;
  clientName: string;
  contactName: string;
  contactPhone: string;
  contactPhone2: string | null;
  address: string;
  country?: string;
  province?: string | null;
  city?: string | null;
  district?: string | null;
  building: string | null;
  adminInfo: string | null;
  additionalInfo: string | null;
  paymentMethod: string;
  paid: boolean;
  deliveryMethod: string;
  salesPrice: number;
  deliveryFee: number;
  price: number;
  itemCount: number;
  items: OrderItem[];
  history: OrderEvent[] | null;
  /** Order processing: document printed, packed, shipped together, refunded after delivery. */
  printedAt?: string | null;
  printCount?: number;
  packedAt?: string | null;
  packedBy?: string | null;
  shipmentNo?: string | null;
  refundedAmount?: number;
};
export type OrderPage = { page: PageResult<Order>; counts: Counts; notProcessed: number };

export type Review = {
  id: number;
  shopId: number;
  source: FeedbackSource;
  productId: number | null;
  productNo: string;
  productName: string;
  kind: ProductKind;
  orderNo: string;
  userName: string;
  rating: number;
  explainScore: number;
  priceScore: number;
  deliveryScore: number;
  content: string;
  photos: number;
  paidPrice: number;
  status: FeedbackStatus;
  rejectReason: string | null;
  createdAt: string;
  moderatedAt: string | null;
};
export type ReviewSummary = {
  average: number;
  total: number;
  byStar: Record<string, number>;
  explain: number;
  price: number;
  delivery: number;
  credit: number;
};
export type ReviewPage = { page: PageResult<Review>; counts: Counts; summary: ReviewSummary };

export type Thread = {
  id: number;
  shopId: number;
  channel: ThreadChannel;
  status: ThreadStatus;
  title: string;
  counterpartName: string;
  lastSender: "SHOP" | "OTHER";
  lastSenderName: string;
  lastAt: string;
  summary: string;
  messages: number;
  createdAt: string;
};
export type ThreadPage = { page: PageResult<Thread>; counts: Counts };
export type Message = {
  id: number;
  threadId: number;
  sender: "SHOP" | "OTHER";
  senderName: string;
  text: string;
  at: string;
  review: MessageReview;
  approved: boolean;
};
export type QueueItem = { message: Message; thread: Thread; shopName: string };
export type AdminChange = {
  id: number;
  shopId: number;
  shopName: string | null;
  kind: string;
  entityType: string;
  entityId: number | null;
  summary: string | null;
  review: MessageReview;
  rejectReason: string | null;
  createdAt: string;
  decidedAt: string | null;
  payload?: Record<string, unknown> | null;
};

export type AdminQuestion = {
  id: number;
  shopId: number;
  shopName: string | null;
  productId: number | null;
  productName: string;
  userName: string;
  content: string;
  askedAt: string;
  review: MessageReview;
  rejectReason: string | null;
  status: string;
  answer: string | null;
  threadMessageId: number | null;
};

export type AuditEntry = {
  id: number;
  actorId: number | null;
  actorRoles: string | null;
  action: string;
  entityType: string;
  entityId: string | null;
  shopId: number | null;
  detail: string | null;
  requestId: string | null;
  at: string;
};

export type ServiceHealth = {
  name: string;
  status: string;
  latencyMs: number;
  cpu?: number;
  heapUsedMb?: number;
  heapMaxMb?: number;
  threads?: number;
  dbActive?: number;
  dbMax?: number;
  requests?: number;
  avgMs?: number;
  maxMs?: number;
  uptimeS?: number;
  serverErrors?: number;
};
export type SystemHealth = { checkedAt: string; services: ServiceHealth[] };

export type PlatformSettings = {
  defaultLocale: "en" | "zh-CN";
  maintenanceMode: boolean;
  maintenanceMessage: string | null;
  lowStockThreshold: number;
  productsPermittedDefault: number;
  /** Hours an order may stay unaccepted before it is overdue and stops its shop. */
  orderProcessHours: number;
  updatedAt: string;
  updatedBy: number | null;
};

// ---- Shop services (finance, ads, classification, promotions, product extras, FAQ) ----

export type Currency = "RMB" | "USD";
export type BillStatus = "WAITING_PAYMENT" | "WAITING_CONFIRM" | "COMPLETED";
export type BillKind = "NOTICE_NEWS" | "IMAGE_AD" | "LOWEST_SERVICE" | "COMMISSION" | "DELIVERY";
export type BillPayMethod = "SHOP_WALLET" | "ALIPAY" | "WECHAT_PAY" | "BANK_TRANSFER";
export type Bill = {
  number: string;
  shopId: number;
  kind: BillKind;
  status: BillStatus;
  amount: number;
  issuedAt: string;
  dueDate: string;
  paidAt: string | null;
  confirmedAt: string | null;
  payMethod: BillPayMethod | null;
};

export type DepositStatus = "PENDING" | "COMPLETED" | "FAILED";
export type DepositMethod = "BANK_TRANSFER" | "ALIPAY" | "WECHAT_PAY" | "PAYPAL";
export type Deposit = {
  id: number;
  number: string;
  shopId: number;
  amount: number;
  currency: Currency;
  method: DepositMethod;
  collateral: boolean;
  requestedAt: string;
  status: DepositStatus;
};

export type AdKind = "NEWS" | "IMAGE" | "CENSOR_NEWS" | "CENSOR_IMAGE";
export type AdStatus = "PAY_CONFIRM" | "WAITING_DISPLAY" | "DISPLAYING" | "REJECTED" | "SUBMITTED" | "UNDER_REVIEW" | "APPROVED";
export type Ad = {
  id: number;
  shopId: number;
  kind: AdKind;
  title: string;
  content: string;
  requestedAt: string;
  displayFrom: string;
  displayTo: string;
  todayVisitors: number;
  totalVisitors: number;
  paid: number;
  status: AdStatus;
  rejectReason: string | null;
  classification: string | null;
  byPoints: boolean;
  description: string | null;
  withContact: boolean;
  withImages: boolean;
  additionalInfo: string | null;
  contactInfo: string | null;
  imageUrl?: string | null;
  /** Image ads: every picture, in slideshow order. */
  imageUrls?: string[];
};

export type MediaReviewStatus = "DRAFT" | "PENDING" | "APPROVED" | "REJECTED";
export type AdminMedia = {
  key: string;
  shopId: number | null;
  shopName: string | null;
  name: string;
  url: string;
  size: number;
  uploadedAt: string;
  uploader: string | null;
  reviewStatus: MediaReviewStatus;
  rejectReason: string | null;
  usedBy: number;
};

export type ClassProductStatus = "SUBMITTED" | "APPROVED" | "REJECTED";
export type ClassProduct = {
  id: number;
  shopId: number;
  classificationId: number;
  classification: string;
  productId: number;
  productNo: string;
  productName: string;
  status: ClassProductStatus;
  rejectReason: string | null;
  addedAt: string;
};

export type PreferentialReview = "PENDING" | "APPROVED" | "REJECTED";
export type PreferentialType = "RATE" | "POINTS";
export type Preferential = {
  id: number;
  product: Product;
  price: number;
  status: string;
  type: PreferentialType;
  value: number;
  start: string;
  end: string;
  addedAt: string;
  rejectReason: string | null;
};

/** A Recommended service request ("Lowest service" in the API): a paid position for some days, reviewed once. */
export type RecommendedRequest = {
  id: number;
  shopId: number;
  position: "CHOICE_1" | "CHOICE_2";
  days: number;
  start: string;
  end: string;
  productNumbers: string[];
  amount: number;
  requestedAt: string;
  review: PreferentialReview;
  rejectReason: string | null;
  decidedAt: string | null;
};

export type PriceRequestStatus = "SUBMITTED" | "REJECTED";
export type MinPriceRequest = {
  id: number;
  shopId: number;
  productId: number;
  productNo: string;
  productName: string;
  currentMin: number | null;
  price: number;
  status: PriceRequestStatus;
  reason: string | null;
  rejectReason: string | null;
  requestedAt: string;
};

export type PhotoStatus = "SUBMITTED" | "ACCEPTED" | "PROGRESSING";
export type PhotoRequest = {
  id: number;
  number: string;
  status: PhotoStatus;
  kind: ProductKind;
  requestedAt: string;
  expectedDate: string | null;
  /** Set when the request is accepted. */
  photographerName?: string | null;
  photographerPhone?: string | null;
  contact: string;
  note: string;
  productCount: number;
  quantity: number;
  address: string;
  building: string;
  way: string;
  shopId: number;
};

export const FAQ_TYPES = ["ORDERS", "DELIVERY", "PRODUCTS", "STORAGE", "PAYMENTS", "ADVERTISING", "EMPLOYEES", "SUGGESTIONS", "ACCOUNT"] as const;
export type FaqType = (typeof FAQ_TYPES)[number];
export const FAQ_LINKS = [
  "ORDERS", "NEW_PRODUCT", "PRODUCTS", "UNDER_REVIEW", "LOWEST_PRICE", "TRASH", "DELIVERY_METHOD", "DELIVERY_REGION",
  "WALLET", "BILLS", "AD_CLASSIFICATION", "EMPLOYEES", "SUGGESTIONS", "MANAGEMENT_INFO", "SETTINGS",
] as const;
export type FaqLink = (typeof FAQ_LINKS)[number];
export type Faq = { id: number; type: FaqType; question: string; answer: string; link: FaqLink; position: number };
export type FaqBody = { type: FaqType; question: string; answer: string; link: FaqLink; position: number };

export type AppNotification = {
  id: number;
  audience: "USER" | "SHOP" | "STAFF";
  type: string;
  params: Record<string, string>;
  linkId: string | null;
  shopId: number | null;
  createdAt: string;
  read: boolean;
};
export type NotificationPage = { items: AppNotification[]; total: number; page: number; size: number; unread: number };
export type UnreadCount = { count: number; latestId: number | null };

export type StorageSummary = {
  products: number;
  totalUnits: number;
  lowStock: number;
  outOfStock: number;
  lowThreshold: number;
  pendingReceipts: number;
  pendingReturns: number;
  returnsManaged: boolean;
};
export type ConsignSummary = { consignors: number; products: number; pendingInventory: number; pendingPrice: number; pendingPayment: number; owed: number };
export type ShopConsignor = {
  id: number;
  shopId: number;
  username: string;
  name: string;
  phone: string | null;
  commissionRate: number;
  status: "ACTIVE" | "DISABLED";
  note: string | null;
  products: number;
  balance: number;
  createdAt: string;
};
export type ShopWarehouse = { storage: StorageSummary; consignment: ConsignSummary; consignors: ShopConsignor[] };
