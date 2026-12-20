package com.healthplus.app.data.shop

import com.healthplus.app.domain.Region

/**
 * China province → city → district catalog for every address picker.
 * English [Region.en] values match shops-service Locations codes. Paths are [province, city, district].
 */
internal object ShootRegions {
    private fun city(en: String, zh: String, vararg districts: Pair<String, String>) =
        Region(en, zh, districts.map { Region(it.first, it.second) }.ifEmpty { listOf(Region(en, zh)) })

    private fun province(en: String, zh: String, vararg cities: Region) = Region(en, zh, cities.toList())

    val CHINA: Region = Region(
        "China",
        "中国",
        listOf(
            province("Beijing", "北京市", city("Beijing", "北京", "Chaoyang" to "朝阳", "Haidian" to "海淀", "Dongcheng" to "东城", "Xicheng" to "西城", "Fengtai" to "丰台")),
            province("Shanghai", "上海市", city("Shanghai", "上海", "Pudong" to "浦东", "Xuhui" to "徐汇", "Jing'an" to "静安", "Huangpu" to "黄浦", "Minhang" to "闵行")),
            province("Tianjin", "天津市", city("Tianjin", "天津", "Heping" to "和平", "Nankai" to "南开", "Hexi" to "河西", "Hedong" to "河东")),
            province("Chongqing", "重庆市", city("Chongqing", "重庆", "Yuzhong" to "渝中", "Jiangbei" to "江北", "Nan'an" to "南岸")),
            province("Hebei", "河北省", city("Shijiazhuang", "石家庄", "Chang'an" to "长安", "Qiaoxi" to "桥西", "Yuhua" to "裕华"), city("Tangshan", "唐山", "Lubei" to "路北", "Lunan" to "路南"), city("Baoding", "保定", "Jingxiu" to "竞秀", "Lianchi" to "莲池"), city("Handan", "邯郸", "Hanshan" to "邯山", "Congtai" to "丛台"), city("Langfang", "廊坊", "Anci" to "安次", "Guangyang" to "广阳")),
            province("Jiangsu", "江苏省", city("Nanjing", "南京", "Gulou" to "鼓楼", "Xuanwu" to "玄武", "Qinhuai" to "秦淮"), city("Suzhou", "苏州", "Gusu" to "姑苏", "Wuzhong" to "吴中", "Industrial Park" to "工业园区"), city("Wuxi", "无锡", "Liangxi" to "梁溪", "Binhu" to "滨湖"), city("Changzhou", "常州", "Tianning" to "天宁", "Zhonglou" to "钟楼"), city("Nantong", "南通", "Chongchuan" to "崇川", "Gangzha" to "港闸"), city("Xuzhou", "徐州", "Yunlong" to "云龙", "Gulou" to "鼓楼")),
            province("Zhejiang", "浙江省", city("Hangzhou", "杭州", "Binjiang" to "滨江", "Xihu" to "西湖", "Gongshu" to "拱墅", "Shangcheng" to "上城"), city("Ningbo", "宁波", "Haishu" to "海曙", "Yinzhou" to "鄞州", "Jiangbei" to "江北"), city("Wenzhou", "温州", "Lucheng" to "鹿城", "Ouhai" to "瓯海"), city("Jiaxing", "嘉兴", "Nanhu" to "南湖", "Xiuzhou" to "秀洲"), city("Shaoxing", "绍兴", "Yuecheng" to "越城", "Keqiao" to "柯桥"), city("Yiwu", "义乌", "Choujiang" to "稠江", "Beiyuan" to "北苑")),
            province("Guangdong", "广东省", city("Guangzhou", "广州", "Tianhe" to "天河", "Yuexiu" to "越秀", "Haizhu" to "海珠", "Baiyun" to "白云"), city("Shenzhen", "深圳", "Nanshan" to "南山", "Futian" to "福田", "Luohu" to "罗湖", "Bao'an" to "宝安"), city("Dongguan", "东莞", "Nancheng" to "南城", "Dongcheng" to "东城", "Songshan Lake" to "松山湖"), city("Foshan", "佛山", "Chancheng" to "禅城", "Nanhai" to "南海", "Shunde" to "顺德"), city("Zhuhai", "珠海", "Xiangzhou" to "香洲", "Doumen" to "斗门"), city("Zhongshan", "中山", "Dongqu" to "东区", "Shiqi" to "石岐"), city("Huizhou", "惠州", "Huicheng" to "惠城", "Huiyang" to "惠阳")),
            province("Sichuan", "四川省", city("Chengdu", "成都", "Wuhou" to "武侯", "Jinjiang" to "锦江", "Qingyang" to "青羊", "Chenghua" to "成华"), city("Mianyang", "绵阳", "Fucheng" to "涪城", "Youxian" to "游仙"), city("Leshan", "乐山", "Shizhong" to "市中", "Shawan" to "沙湾"), city("Yibin", "宜宾", "Cuiping" to "翠屏", "Xuzhou" to "叙州")),
            province("Hubei", "湖北省", city("Wuhan", "武汉", "Wuchang" to "武昌", "Hankou" to "汉口", "Hongshan" to "洪山"), city("Yichang", "宜昌", "Xiling" to "西陵", "Wujiagang" to "伍家岗"), city("Xiangyang", "襄阳", "Xiangcheng" to "襄城", "Fancheng" to "樊城")),
            province("Shandong", "山东省", city("Jinan", "济南", "Lixia" to "历下", "Shizhong" to "市中", "Tianqiao" to "天桥"), city("Qingdao", "青岛", "Shinan" to "市南", "Shibei" to "市北", "Laoshan" to "崂山"), city("Yantai", "烟台", "Zhifu" to "芝罘", "Laishan" to "莱山"), city("Weifang", "潍坊", "Kuiwen" to "奎文", "Weicheng" to "潍城"), city("Linyi", "临沂", "Lanshan" to "兰山", "Luozhuang" to "罗庄")),
            province("Henan", "河南省", city("Zhengzhou", "郑州", "Jinshui" to "金水", "Erqi" to "二七", "Zhongyuan" to "中原"), city("Luoyang", "洛阳", "Xigong" to "西工", "Laocheng" to "老城"), city("Kaifeng", "开封", "Gulou" to "鼓楼", "Longting" to "龙亭")),
            province("Hunan", "湖南省", city("Changsha", "长沙", "Yuelu" to "岳麓", "Furong" to "芙蓉", "Tianxin" to "天心"), city("Zhuzhou", "株洲", "Tianyuan" to "天元", "Hetang" to "荷塘"), city("Yueyang", "岳阳", "Yueyanglou" to "岳阳楼", "Yunxi" to "云溪")),
            province("Fujian", "福建省", city("Fuzhou", "福州", "Gulou" to "鼓楼", "Taijiang" to "台江", "Cangshan" to "仓山"), city("Xiamen", "厦门", "Siming" to "思明", "Huli" to "湖里", "Jimei" to "集美"), city("Quanzhou", "泉州", "Licheng" to "鲤城", "Fengze" to "丰泽")),
            province("Anhui", "安徽省", city("Hefei", "合肥", "Shushan" to "蜀山", "Baohe" to "包河", "Yaohai" to "瑶海"), city("Wuhu", "芜湖", "Jinghu" to "镜湖", "Yijiang" to "弋江"), city("Bengbu", "蚌埠", "Bengshan" to "蚌山", "Longzihu" to "龙子湖")),
            province("Jiangxi", "江西省", city("Nanchang", "南昌", "Donghu" to "东湖", "Xihu" to "西湖", "Qingshanhu" to "青山湖"), city("Ganzhou", "赣州", "Zhanggong" to "章贡", "Nankang" to "南康"), city("Jiujiang", "九江", "Xunyang" to "浔阳", "Lianxi" to "濂溪")),
            province("Liaoning", "辽宁省", city("Shenyang", "沈阳", "Heping" to "和平", "Shenhe" to "沈河", "Huanggu" to "皇姑"), city("Dalian", "大连", "Zhongshan" to "中山", "Xigang" to "西岗", "Shahekou" to "沙河口"), city("Anshan", "鞍山", "Tiedong" to "铁东", "Tiexi" to "铁西")),
            province("Jilin", "吉林省", city("Changchun", "长春", "Nanguan" to "南关", "Chaoyang" to "朝阳", "Kuancheng" to "宽城"), city("Jilin", "吉林", "Chuanying" to "船营", "Longtan" to "龙潭")),
            province("Heilongjiang", "黑龙江省", city("Harbin", "哈尔滨", "Daoli" to "道里", "Nangang" to "南岗", "Daowai" to "道外"), city("Daqing", "大庆", "Sartu" to "萨尔图", "Ranghulu" to "让胡路"), city("Qiqihar", "齐齐哈尔", "Longsha" to "龙沙", "Jianhua" to "建华")),
            province("Shaanxi", "陕西省", city("Xi'an", "西安", "Yanta" to "雁塔", "Beilin" to "碑林", "Weiyang" to "未央"), city("Xianyang", "咸阳", "Qindu" to "秦都", "Weicheng" to "渭城"), city("Baoji", "宝鸡", "Weibin" to "渭滨", "Jintai" to "金台")),
            province("Shanxi", "山西省", city("Taiyuan", "太原", "Xiaodian" to "小店", "Yingze" to "迎泽", "Wanbailin" to "万柏林"), city("Datong", "大同", "Pingcheng" to "平城", "Yungang" to "云冈"), city("Changzhi", "长治", "Luzhou" to "潞州", "Shangdang" to "上党")),
            province("Yunnan", "云南省", city("Kunming", "昆明", "Wuhua" to "五华", "Panlong" to "盘龙", "Guandu" to "官渡"), city("Dali", "大理", "Dali" to "大理", "Xiaguan" to "下关"), city("Lijiang", "丽江", "Gucheng" to "古城", "Yulong" to "玉龙")),
            province("Guizhou", "贵州省", city("Guiyang", "贵阳", "Nanming" to "南明", "Yunyan" to "云岩", "Guanshanhu" to "观山湖"), city("Zunyi", "遵义", "Honghuagang" to "红花岗", "Huichuan" to "汇川")),
            province("Guangxi", "广西", city("Nanning", "南宁", "Qingxiu" to "青秀", "Xingning" to "兴宁", "Xixiangtang" to "西乡塘"), city("Guilin", "桂林", "Xiufeng" to "秀峰", "Qixing" to "七星"), city("Liuzhou", "柳州", "Chengzhong" to "城中", "Liubei" to "柳北")),
            province("Hainan", "海南省", city("Haikou", "海口", "Longhua" to "龙华", "Meilan" to "美兰", "Qiongshan" to "琼山"), city("Sanya", "三亚", "Jiyang" to "吉阳", "Tianya" to "天涯")),
            province("Gansu", "甘肃省", city("Lanzhou", "兰州", "Chengguan" to "城关", "Qilihe" to "七里河", "Anning" to "安宁"), city("Tianshui", "天水", "Qinzhou" to "秦州", "Maiji" to "麦积")),
            province("Inner Mongolia", "内蒙古", city("Hohhot", "呼和浩特", "Xincheng" to "新城", "Huimin" to "回民", "Saihan" to "赛罕"), city("Baotou", "包头", "Kundulun" to "昆都仑", "Qingshan" to "青山"), city("Ordos", "鄂尔多斯", "Dongsheng" to "东胜", "Kangbashi" to "康巴什")),
            province("Xinjiang", "新疆", city("Urumqi", "乌鲁木齐", "Tianshan" to "天山", "Saybag" to "沙依巴克", "Xinshi" to "新市"), city("Kashgar", "喀什", "Kashgar" to "喀什")),
            province("Ningxia", "宁夏", city("Yinchuan", "银川", "Xingqing" to "兴庆", "Jinfeng" to "金凤", "Xixia" to "西夏")),
            province("Qinghai", "青海省", city("Xining", "西宁", "Chengzhong" to "城中", "Chengdong" to "城东", "Chengxi" to "城西")),
            province("Tibet", "西藏", city("Lhasa", "拉萨", "Chengguan" to "城关", "Doilungdeqen" to "堆龙德庆")),
            province("Hong Kong", "香港", city("Hong Kong", "香港", "Central" to "中环", "Kowloon" to "九龙", "Sha Tin" to "沙田")),
            province("Macau", "澳门", city("Macau", "澳门", "Macau Peninsula" to "澳门半岛", "Taipa" to "氹仔", "Coloane" to "路环")),
            province("Taiwan", "台湾", city("Taipei", "台北", "Da'an" to "大安", "Xinyi" to "信义", "Zhongzheng" to "中正"), city("Kaohsiung", "高雄", "Lingya" to "苓雅", "Zuoying" to "左营"), city("Taichung", "台中", "West" to "西区", "North" to "北区", "Xitun" to "西屯")),
        ),
    )

    val ALL: List<Region> = listOf(CHINA)

    fun provinces(): List<Region> = CHINA.children

    /** Resolve [province, city, district]. Ignores a leading China country code. */
    fun find(province: String?, city: String?, district: String?): List<Region> {
        val pCode = if (province == CHINA.en) city else province
        val yCode = if (province == CHINA.en) district else city
        val dCode = if (province == CHINA.en) null else district
        val p = CHINA.children.firstOrNull { it.en == pCode } ?: return emptyList()
        val y = p.children.firstOrNull { it.en == yCode } ?: return listOf(p)
        val d = y.children.firstOrNull { it.en == dCode } ?: return listOf(p, y)
        return listOf(p, y, d)
    }
}
