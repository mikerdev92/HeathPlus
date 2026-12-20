package com.healthplus.seeder

import com.healthplus.shops.domain.ProductKind
import kotlin.random.Random

/** Word lists for realistic sample data, in the style of the app's example data (English text, pinyin names). */
object Data {
    val surnames = listOf(
        "Wang", "Li", "Zhang", "Liu", "Chen", "Yang", "Huang", "Zhao", "Wu", "Zhou", "Xu", "Sun", "Ma", "Zhu", "Hu",
        "Guo", "He", "Lin", "Gao", "Luo", "Zheng", "Liang", "Song", "Tang", "Deng", "Feng", "Han", "Cao", "Peng", "Xie",
    )
    val givenNames = listOf(
        "Wei", "Fang", "Na", "Min", "Jing", "Li", "Qiang", "Lei", "Jun", "Yang", "Yong", "Yan", "Jie", "Tao", "Ming",
        "Chao", "Xiu", "Xia", "Hui", "Ping", "Gang", "Hong", "Yu", "Bo", "Lan", "Kai", "Ning", "Rui", "Xin", "Hao",
        "Jia", "Ying", "Peng", "Lin", "Dan", "Qing", "Fei", "Yi", "Zhen", "Shan",
    )

    class City(val name: String, val province: String, val districts: List<String>)

    val cities = listOf(
        City("Beijing", "Beijing", listOf("Chaoyang", "Haidian", "Dongcheng", "Xicheng", "Fengtai")),
        City("Shanghai", "Shanghai", listOf("Pudong", "Xuhui", "Jing'an", "Huangpu", "Minhang")),
        City("Hangzhou", "Zhejiang", listOf("Binjiang", "Xihu", "Gongshu", "Shangcheng")),
        City("Guangzhou", "Guangdong", listOf("Tianhe", "Yuexiu", "Haizhu", "Baiyun")),
        City("Shenzhen", "Guangdong", listOf("Nanshan", "Futian", "Luohu", "Bao'an")),
        City("Chengdu", "Sichuan", listOf("Wuhou", "Jinjiang", "Qingyang", "Chenghua")),
        City("Chongqing", "Chongqing", listOf("Yuzhong", "Jiangbei", "Nan'an")),
        City("Wuhan", "Hubei", listOf("Wuchang", "Hankou", "Hongshan")),
        City("Nanjing", "Jiangsu", listOf("Gulou", "Xuanwu", "Qinhuai")),
        City("Dongguan", "Guangdong", listOf("Nancheng", "Dongcheng", "Songshan Lake")),
    )
    val roads = listOf(
        "Changjiang Road", "Dongfeng Road", "Renmin Road", "Zhongshan Road", "Jiefang Road", "Heping Street",
        "Xinhua Road", "Jianshe Road", "Wenhua Road", "Huaihai Road", "Yan'an Road", "Binhe Avenue", "Kexue Avenue",
    )
    val buildings = listOf("Building", "Tower", "Block", "Garden", "Residence", "Plaza")
    val shopSuffixes = listOf("Pharmacy", "Health Store", "Medical Supplies", "Wellness Shop", "Drugstore", "Care Center")
    val shopPrefixes = listOf("Kangning", "Tongren", "BaiCao", "Sunrise", "Pure Life", "CareWell", "Jinkang", "Anxin", "Yikang", "Huamei", "Ruifeng", "Shoukang")
    val brands = listOf("HealthPlus", "Kangning", "Tongren", "BaiCao", "Yunnan", "Zhongtian", "Sunrise", "Pure Life", "CareWell", "Jinkang")

    val products: Map<ProductKind, List<String>> = mapOf(
        ProductKind.VITAMIN to listOf(
            "Vitamin C 1000 mg", "Calcium + Vitamin D3", "Fish oil capsules", "Multivitamin for adults", "Vitamin B complex",
            "Zinc tablets", "Folic acid 400 mcg", "Probiotic capsules", "Iron + Vitamin C", "Children's chewable vitamins",
            "Vitamin E soft gels", "Magnesium citrate", "Lutein eye support", "Coenzyme Q10", "Daily vitamin pack",
        ),
        ProductKind.DEVICE to listOf(
            "Blood pressure monitor", "Digital thermometer", "Ear thermometer (infrared)", "Blood glucose meter",
            "Pulse oximeter", "Compressor nebuliser", "Electric heating pad", "Body fat scale", "Hearing amplifier",
            "TENS massager", "Weekly pill organiser", "Folding walking cane",
        ),
        ProductKind.MASK to listOf(
            "Face masks (50 pcs)", "KN95 masks (20 pcs)", "Children's masks (30 pcs)", "Surgical masks", "Reusable cotton mask",
            "Family mask box", "Sleeping eye mask", "Cold compress eye mask",
        ),
        ProductKind.CARE to listOf(
            "Hand sanitiser 500 ml", "Baby care starter", "First aid kit", "Moisturising cream", "Sunscreen SPF50",
            "Wet wipes (80 pcs)", "Cotton swabs", "Assorted bandages", "Lubricating eye drops", "Medicated lip balm",
            "Sensitive toothpaste", "Travel care kit",
        ),
        ProductKind.MEDICINE to listOf(
            "Cough syrup 120 ml", "Ibuprofen 200 mg", "Paracetamol 500 mg", "Allergy relief tablets", "Antacid chewables",
            "Cold & flu granules", "Throat lozenges", "Loratadine 10 mg", "Oral rehydration salts", "Digestive enzyme tablets",
            "Burn relief ointment", "Motion sickness tablets",
        ),
    )

    /** Base price range (RMB) per kind. */
    val priceRange: Map<ProductKind, Pair<Int, Int>> = mapOf(
        ProductKind.VITAMIN to (29 to 268), ProductKind.DEVICE to (39 to 899), ProductKind.MASK to (9 to 89),
        ProductKind.CARE to (8 to 159), ProductKind.MEDICINE to (6 to 128),
    )

    /** Variant specs per kind; colours carry a swatch (0xRRGGBB). */
    val specs: Map<ProductKind, List<Pair<String, Long?>>> = mapOf(
        ProductKind.VITAMIN to listOf("60 tablets" to null, "120 tablets" to null, "180 tablets" to null),
        ProductKind.DEVICE to listOf("White" to 0xFFFFFFL, "Grey" to 0x9E9E9EL, "Blue" to 0x1E88E5L),
        ProductKind.MASK to listOf("Box of 24" to null, "Box of 48" to null, "Box of 100" to null),
        ProductKind.CARE to listOf("100 ml" to null, "250 ml" to null, "500 ml" to null),
        ProductKind.MEDICINE to listOf("12 tablets" to null, "24 tablets" to null, "48 tablets" to null),
    )

    val descriptions = listOf(
        "Store in a cool, dry place away from direct sunlight.",
        "Suitable for the whole family. Read the leaflet before use.",
        "Genuine product supplied by an authorised distributor.",
        "Before and after exercise.",
        "Exam season and school days.",
        "A small kit for the road.",
        "Babies and young children.",
        "Take with meals. Do not exceed the recommended daily dose.",
        "Easy to use at home; results in seconds.",
    )

    val rejectReasons = listOf(
        "The product images are unclear. Please upload sharper photos.",
        "The price approval number is missing.",
        "The description makes medical claims that are not allowed.",
        "The product category does not match the item.",
        "The business licence does not cover this product type.",
    )
    val banReasons = listOf(
        "Reported by customers for a misleading description.",
        "The supplier's licence expired.",
        "Batch recalled by the manufacturer.",
        "Repeated price complaints.",
    )
    val inventoryNotes = mapOf(
        "REQUEST" to listOf("Restocked from the warehouse", "Supplier delivery received", "Weekly restock"),
        "INVENTORY_UPGRADE" to listOf("Stock count after inventory upgrade", "Moved stock from the second store"),
        "SUMMATION" to listOf("Monthly stock summation", "Quarter-end count"),
        "ERROR" to listOf("Correction of a counting error", "Damaged items removed"),
    )
    val priceNotes = listOf("Supplier price change", "Seasonal promotion", "Matched the market price", "Promotion ended")

    val cancelReasons = listOf("Changed my mind.", "Ordered by mistake.", "Delivery is too late.", "Found a better price.", "Out of stock.")
    val requestReasons = listOf(
        "Cancel request: the delivery time no longer suits me.",
        "Return request: the box was damaged.",
        "Return request: wrong size delivered.",
        "Cancel request: ordered twice by mistake.",
    )
    val orderNotes = listOf("Call before delivery.", "Deliver after 6 pm.", "Leave at the front desk.", "Please pack carefully.", null, null, null)
    val adminInfo = listOf("Customer asked for an invoice.", "VIP customer.", "Second delivery attempt.", null, null, null, null, null)

    val reviews: Map<Int, List<String>> = mapOf(
        5 to listOf(
            "Fast delivery and well packed. Will buy again.", "Exactly as described, genuine product.",
            "Great price and the pharmacist answered all my questions.", "My parents use it every day. Very satisfied.",
            "Arrived the same day. Excellent service!",
        ),
        4 to listOf(
            "Good product, delivery was a little slow.", "Works well. The box was slightly dented.",
            "Good value for money.", "Happy with it, but the instructions are only in Chinese.",
        ),
        3 to listOf("It is okay. Nothing special.", "Average. Took three days to arrive.", "The product is fine, the packaging was poor."),
        2 to listOf("The courier was late and did not call.", "Expiry date is closer than I expected.", "Not as effective as the description says."),
        1 to listOf("Wrong item delivered.", "The package was damaged and nobody replied to my messages.", "Very disappointed."),
    )
    val reviewRejectReasons = listOf("Contains contact details or advertising.", "Contains offensive language.", "Not related to the product.")

    val questions = listOf(
        "Can I take this together with my blood pressure medicine?", "Is this suitable for children under six?",
        "How long does one box last?", "Is it safe during pregnancy?", "Do you deliver to the suburbs?",
        "When will the larger size be back in stock?", "Does it need to be kept in the fridge?",
        "Is there a sugar-free version?", "Can I get an invoice for my company?", "How accurate is the reading?",
    )

    val devices = listOf("Huawei P60", "Xiaomi 14", "OPPO Reno 11", "vivo X100", "Honor 90", "iPhone 13", "Redmi Note 12")
    val customRoles = listOf("Night shift", "Trainee", "Store supervisor", "Online sales")

    val userThreadTitles = listOf(
        "Delivery was late", "Wrong item in my order", "Question about a refund", "Price is higher than the label",
        "Request for an invoice", "Rude courier", "Product expired soon after delivery", "Suggestion: longer opening hours",
    )
    val adminThreadTitles = listOf(
        "Business licence renewal", "Ad placement request", "Delivery region change", "Cold-chain delivery rules",
        "Account access for staff", "Add more vitamin brands", "Category banner", "Fee statement question",
    )
    val petitionTitles = listOf(
        "Proposal: home delivery for elderly customers", "Petition: open on public holidays", "Special opinion on mask prices",
        "Proposal: loyalty points", "Petition: more parking near the store",
    )
    val otherLines = listOf(
        "Hello, I would like to follow up on this.", "Thank you for the quick reply.", "Could you check again, please?",
        "The courier has not called me yet.", "Please confirm when this will be fixed.", "I have attached the order number.",
        "We have reviewed your request and need more documents.", "Approved. Please check the settings page.",
        "This has been forwarded to the responsible department.", "Is there anything else we can help with?",
    )
    val shopLines = listOf(
        "Sorry for the trouble. We are checking with the courier.", "We have refunded the difference.",
        "Thank you for your suggestion. We will discuss it this week.", "The documents were uploaded today.",
        "Could you share a photo of the package?", "We will send a replacement tomorrow morning.",
        "Please let us know if it happens again.", "Noted, we have updated our process.",
    )

    val notices = listOf(
        "System maintenance this Sunday" to "The platform will be unavailable from 02:00 to 04:00 for scheduled maintenance. Orders placed before then are not affected.",
        "New cold-chain delivery rules" to "From next month, refrigerated medicines must be shipped with temperature logs. See the delivery settings page.",
        "Holiday opening hours" to "Please update your opening hours for the coming public holiday so customers see the right times.",
        "Price approval numbers required" to "Listings of regulated medicines now need a price approval number before review.",
        "Fee statement available" to "Your monthly fee statement is ready under Finance.",
        "Mask price monitoring" to "Mask prices are monitored during the flu season. Listings above the reference price may be reviewed.",
        "New review moderation policy" to "Customer reviews with contact details or advertising will be rejected automatically.",
        "Promotion week sign-up" to "Sign up for the platform promotion week before the 20th to appear on the home page banner.",
        "App update" to "A new version of the shop app is available with faster order lists and offline support.",
        "Invoice rules updated" to "Electronic invoices are now issued automatically for company customers.",
    )

    fun <T> Random.pick(list: List<T>): T = list[nextInt(list.size)]

    /** Picks an index by weight. */
    fun Random.weighted(vararg weights: Int): Int {
        var r = nextInt(weights.sum())
        weights.forEachIndexed { i, w -> if (r < w) return i; r -= w }
        return weights.lastIndex
    }

    fun Random.personName() = "${pick(surnames)} ${pick(givenNames)}"

    /** 11 digits starting with 199 or 197 (Patterns.MOBILE). */
    fun Random.mobile() = (if (nextBoolean()) "199" else "197") + nextInt(100_000_000).toString().padStart(8, '0')

    fun Random.address(city: City = pick(cities)): String =
        "${nextInt(1, 300)} ${pick(roads)}, ${pick(city.districts)}, ${city.name}"

    fun Random.building() = "${pick(buildings)} ${nextInt(1, 30)}, Room ${nextInt(1, 30)}${nextInt(1, 9).toString().padStart(2, '0')}"
}
