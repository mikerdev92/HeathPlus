package com.healthplus.orders.geo

import com.healthplus.common.error.ApiException
import java.io.Serializable

/** One district (区) in a city. [code] is the stored English name. */
data class DistrictNode(val code: String, val name: String) : Serializable

data class CityNode(val code: String, val name: String, val districts: List<DistrictNode>) : Serializable

data class ProvinceNode(val code: String, val name: String, val cities: List<CityNode>) : Serializable

data class CountryNode(val code: String, val name: String, val provinces: List<ProvinceNode>) : Serializable

data class LocationCatalog(val countries: List<CountryNode>) : Serializable

/** Resolved China address: country is always China. */
data class Geo(val country: String = "China", val province: String, val city: String, val district: String)

/**
 * China province → city → district catalog used by every address picker and the dashboard geo filters.
 * Country is always China. [code] values are stored on shops, orders and buyer addresses.
 */
object Locations {
    private fun city(code: String, vararg districts: String) =
        CityNode(code, code, (if (districts.isEmpty()) listOf(code) else districts.toList()).map { DistrictNode(it, it) })

    private fun p(code: String, vararg cities: CityNode) = ProvinceNode(code, code, cities.toList())

    val CATALOG: LocationCatalog = LocationCatalog(
        listOf(
            CountryNode(
                "China",
                "China",
                listOf(
                    p("Beijing", city("Beijing", "Chaoyang", "Haidian", "Dongcheng", "Xicheng", "Fengtai")),
                    p("Shanghai", city("Shanghai", "Pudong", "Xuhui", "Jing'an", "Huangpu", "Minhang")),
                    p("Tianjin", city("Tianjin", "Heping", "Nankai", "Hexi", "Hedong")),
                    p("Chongqing", city("Chongqing", "Yuzhong", "Jiangbei", "Nan'an")),
                    p("Hebei", city("Shijiazhuang", "Chang'an", "Qiaoxi", "Yuhua"), city("Tangshan", "Lubei", "Lunan"), city("Baoding", "Jingxiu", "Lianchi"), city("Handan", "Hanshan", "Congtai"), city("Langfang", "Anci", "Guangyang")),
                    p("Shanxi", city("Taiyuan", "Xiaodian", "Yingze", "Wanbailin"), city("Datong", "Pingcheng", "Yungang"), city("Changzhi", "Luzhou", "Shangdang")),
                    p("Inner Mongolia", city("Hohhot", "Xincheng", "Huimin", "Saihan"), city("Baotou", "Kundulun", "Qingshan"), city("Ordos", "Dongsheng", "Kangbashi")),
                    p("Liaoning", city("Shenyang", "Heping", "Shenhe", "Huanggu"), city("Dalian", "Zhongshan", "Xigang", "Shahekou"), city("Anshan", "Tiedong", "Tiexi")),
                    p("Jilin", city("Changchun", "Nanguan", "Chaoyang", "Kuancheng"), city("Jilin", "Chuanying", "Longtan")),
                    p("Heilongjiang", city("Harbin", "Daoli", "Nangang", "Daowai"), city("Daqing", "Sartu", "Ranghulu"), city("Qiqihar", "Longsha", "Jianhua")),
                    p("Jiangsu", city("Nanjing", "Gulou", "Xuanwu", "Qinhuai"), city("Suzhou", "Gusu", "Wuzhong", "Industrial Park"), city("Wuxi", "Liangxi", "Binhu"), city("Changzhou", "Tianning", "Zhonglou"), city("Nantong", "Chongchuan", "Gangzha"), city("Xuzhou", "Yunlong", "Gulou")),
                    p("Zhejiang", city("Hangzhou", "Binjiang", "Xihu", "Gongshu", "Shangcheng"), city("Ningbo", "Haishu", "Yinzhou", "Jiangbei"), city("Wenzhou", "Lucheng", "Ouhai"), city("Jiaxing", "Nanhu", "Xiuzhou"), city("Shaoxing", "Yuecheng", "Keqiao"), city("Yiwu", "Choujiang", "Beiyuan")),
                    p("Anhui", city("Hefei", "Shushan", "Baohe", "Yaohai"), city("Wuhu", "Jinghu", "Yijiang"), city("Bengbu", "Bengshan", "Longzihu")),
                    p("Fujian", city("Fuzhou", "Gulou", "Taijiang", "Cangshan"), city("Xiamen", "Siming", "Huli", "Jimei"), city("Quanzhou", "Licheng", "Fengze")),
                    p("Jiangxi", city("Nanchang", "Donghu", "Xihu", "Qingshanhu"), city("Ganzhou", "Zhanggong", "Nankang"), city("Jiujiang", "Xunyang", "Lianxi")),
                    p("Shandong", city("Jinan", "Lixia", "Shizhong", "Tianqiao"), city("Qingdao", "Shinan", "Shibei", "Laoshan"), city("Yantai", "Zhifu", "Laishan"), city("Weifang", "Kuiwen", "Weicheng"), city("Linyi", "Lanshan", "Luozhuang")),
                    p("Henan", city("Zhengzhou", "Jinshui", "Erqi", "Zhongyuan"), city("Luoyang", "Xigong", "Laocheng"), city("Kaifeng", "Gulou", "Longting")),
                    p("Hubei", city("Wuhan", "Wuchang", "Hankou", "Hongshan"), city("Yichang", "Xiling", "Wujiagang"), city("Xiangyang", "Xiangcheng", "Fancheng")),
                    p("Hunan", city("Changsha", "Yuelu", "Furong", "Tianxin"), city("Zhuzhou", "Tianyuan", "Hetang"), city("Yueyang", "Yueyanglou", "Yunxi")),
                    p("Guangdong", city("Guangzhou", "Tianhe", "Yuexiu", "Haizhu", "Baiyun"), city("Shenzhen", "Nanshan", "Futian", "Luohu", "Bao'an"), city("Dongguan", "Nancheng", "Dongcheng", "Songshan Lake"), city("Foshan", "Chancheng", "Nanhai", "Shunde"), city("Zhuhai", "Xiangzhou", "Doumen"), city("Zhongshan", "Dongqu", "Shiqi"), city("Huizhou", "Huicheng", "Huiyang")),
                    p("Guangxi", city("Nanning", "Qingxiu", "Xingning", "Xixiangtang"), city("Guilin", "Xiufeng", "Qixing"), city("Liuzhou", "Chengzhong", "Liubei")),
                    p("Hainan", city("Haikou", "Longhua", "Meilan", "Qiongshan"), city("Sanya", "Jiyang", "Tianya")),
                    p("Sichuan", city("Chengdu", "Wuhou", "Jinjiang", "Qingyang", "Chenghua"), city("Mianyang", "Fucheng", "Youxian"), city("Leshan", "Shizhong", "Shawan"), city("Yibin", "Cuiping", "Xuzhou")),
                    p("Guizhou", city("Guiyang", "Nanming", "Yunyan", "Guanshanhu"), city("Zunyi", "Honghuagang", "Huichuan")),
                    p("Yunnan", city("Kunming", "Wuhua", "Panlong", "Guandu"), city("Dali", "Dali", "Xiaguan"), city("Lijiang", "Gucheng", "Yulong")),
                    p("Tibet", city("Lhasa", "Chengguan", "Doilungdeqen")),
                    p("Shaanxi", city("Xi'an", "Yanta", "Beilin", "Weiyang"), city("Xianyang", "Qindu", "Weicheng"), city("Baoji", "Weibin", "Jintai")),
                    p("Gansu", city("Lanzhou", "Chengguan", "Qilihe", "Anning"), city("Tianshui", "Qinzhou", "Maiji")),
                    p("Qinghai", city("Xining", "Chengzhong", "Chengdong", "Chengxi")),
                    p("Ningxia", city("Yinchuan", "Xingqing", "Jinfeng", "Xixia")),
                    p("Xinjiang", city("Urumqi", "Tianshan", "Saybag", "Xinshi"), city("Kashgar", "Kashgar")),
                    p("Hong Kong", city("Hong Kong", "Central", "Kowloon", "Sha Tin")),
                    p("Macau", city("Macau", "Macau Peninsula", "Taipa", "Coloane")),
                    p("Taiwan", city("Taipei", "Da'an", "Xinyi", "Zhongzheng"), city("Kaohsiung", "Lingya", "Zuoying"), city("Taichung", "West", "North", "Xitun")),
                ),
            ),
        ),
    )

    private val byCountry: Map<String, CountryNode> = CATALOG.countries.associateBy { it.code }
    private val byProvince: Map<Pair<String, String>, ProvinceNode> =
        CATALOG.countries.flatMap { c -> c.provinces.map { (c.code to it.code) to it } }.toMap()

    fun country(code: String): CountryNode? = byCountry[code]
    fun provinces(country: String): List<ProvinceNode> = byCountry[country]?.provinces.orEmpty()
    fun cities(country: String, province: String): List<CityNode> = byProvince[country to province]?.cities.orEmpty()
    fun districts(country: String, province: String, city: String): List<DistrictNode> =
        cities(country, province).firstOrNull { it.code == city }?.districts.orEmpty()

    fun isValid(country: String, province: String, city: String, district: String): Boolean =
        districts(country, province, city).any { it.code == district }

    /** Throws when the province / city / district trio is not in the catalog. */
    fun require(country: String?, province: String?, city: String?, district: String?) {
        val c = country?.trim().orEmpty().ifEmpty { "China" }
        val p = province?.trim().orEmpty()
        val y = city?.trim().orEmpty()
        val d = district?.trim().orEmpty()
        if (p.isEmpty() || y.isEmpty() || d.isEmpty() || !isValid(c, p, y, d)) {
            throw ApiException.badRequest("INVALID_LOCATION", "Choose a province, city and district from the list")
        }
    }

    /**
     * Infers China province / city / district from a free-text address that contains a known district or city name
     * (seeder and legacy rows). Returns null when nothing matches.
     */
    fun inferChina(address: String): Geo? {
        val china = byCountry["China"] ?: return null
        for (prov in china.provinces) {
            for (city in prov.cities) {
                for (d in city.districts) {
                    if (address.contains(d.code, ignoreCase = true)) return Geo("China", prov.code, city.code, d.code)
                }
            }
        }
        for (prov in china.provinces) {
            for (city in prov.cities) {
                if (address.contains(city.code, ignoreCase = true)) {
                    return Geo("China", prov.code, city.code, city.districts.first().code)
                }
            }
        }
        return null
    }
}
