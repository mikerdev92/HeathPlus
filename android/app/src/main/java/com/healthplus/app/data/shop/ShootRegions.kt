package com.healthplus.app.data.shop

import com.healthplus.app.domain.Region

/**
 * Provinces, cities and districts offered in the shoot address picker of a photography request (a fixed list
 * shipped with the app; the request stores the chosen "province / city / district" as text).
 */
internal object ShootRegions {
    val ALL: List<Region> = listOf(
        Region("Beijing", "北京市", listOf(
            Region("Beijing", "北京市", listOf(
                Region("Dongcheng", "东城区"), Region("Xicheng", "西城区"), Region("Chaoyang", "朝阳区"), Region("Haidian", "海淀区"),
            )),
        )),
        Region("Shanghai", "上海市", listOf(
            Region("Shanghai", "上海市", listOf(
                Region("Huangpu", "黄浦区"), Region("Xuhui", "徐汇区"), Region("Jing'an", "静安区"), Region("Pudong", "浦东新区"),
            )),
        )),
        Region("Guangdong", "广东省", listOf(
            Region("Guangzhou", "广州市", listOf(Region("Tianhe", "天河区"), Region("Yuexiu", "越秀区"), Region("Haizhu", "海珠区"))),
            Region("Shenzhen", "深圳市", listOf(Region("Futian", "福田区"), Region("Nanshan", "南山区"), Region("Luohu", "罗湖区"))),
            Region("Dongguan", "东莞市", listOf(Region("Nancheng", "南城街道"), Region("Dongcheng", "东城街道"))),
        )),
        Region("Zhejiang", "浙江省", listOf(
            Region("Hangzhou", "杭州市", listOf(Region("Shangcheng", "上城区"), Region("Xihu", "西湖区"), Region("Binjiang", "滨江区"))),
            Region("Ningbo", "宁波市", listOf(Region("Haishu", "海曙区"), Region("Yinzhou", "鄞州区"))),
        )),
        Region("Jiangsu", "江苏省", listOf(
            Region("Nanjing", "南京市", listOf(Region("Xuanwu", "玄武区"), Region("Gulou", "鼓楼区"), Region("Jianye", "建邺区"))),
            Region("Suzhou", "苏州市", listOf(Region("Gusu", "姑苏区"), Region("Wuzhong", "吴中区"), Region("Industrial Park", "工业园区"))),
        )),
        Region("Sichuan", "四川省", listOf(
            Region("Chengdu", "成都市", listOf(Region("Jinjiang", "锦江区"), Region("Wuhou", "武侯区"), Region("Qingyang", "青羊区"))),
        )),
    )
}
