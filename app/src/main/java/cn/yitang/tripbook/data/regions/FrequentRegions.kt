package cn.yitang.tripbook.data.regions

/**
 * 常跑的地区。
 *
 * 【为什么是写死的常量，而不是「按使用频率自动算」】
 * 常用的判定有现成的两条路：数数据库里出现次数、数城市选择器点过几次。
 * 但两条都有个共同毛病——**新手机上第一次打开是空的**，
 * 而「我爸常跑皖南、湖南、江西」这件事，不需要数据挖掘也知道。
 *
 * 所以这里给它一个固定起点：装上就有得点，越用「最近」那一栏越准。
 *
 * 【为什么湖南、江西是整省，安徽只列南部】
 * 湖南、江西基本跑遍全省（长沙—常德—衡阳—赣州这条线很常见），
 * 安徽北边（阜阳、亳州、宿州）反而很少去，
 * 全列进来只会让第一屏变长、点错概率变高。
 */
data class FrequentGroup(
    val label: String,
    val cities: List<String>
)

object Frequent {

    val groups: List<FrequentGroup> = listOf(
        // 皖南：从芜湖往南这一片，跑得最多
        FrequentGroup(
            label = "安徽南部",
            cities = listOf("芜湖", "马鞍山", "宣城", "铜陵", "池州", "黄山", "安庆")
        ),
        FrequentGroup(
            label = "湖南",
            cities = listOf(
                "长沙", "株洲", "湘潭", "衡阳", "邵阳", "岳阳", "常德",
                "张家界", "益阳", "郴州", "永州", "怀化", "娄底", "湘西"
            )
        ),
        FrequentGroup(
            label = "江西",
            cities = listOf(
                "南昌", "九江", "景德镇", "上饶", "鹰潭", "抚州",
                "宜春", "萍乡", "新余", "吉安", "赣州"
            )
        )
    )
}