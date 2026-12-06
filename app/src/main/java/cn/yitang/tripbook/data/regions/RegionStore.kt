package cn.yitang.tripbook.data.regions

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 地名树的一层：省 → 市 → 区县。
 *
 * 【为什么区县只是字符串，市却要单独一个类】
 * 市需要挂它下面的区县；区县是叶子，没有下一层。
 * 少一层嵌套，解析和遍历都简单一半。
 */
data class CityNode(
    val name: String,
    /** 该市下的区县名，**保留全名**（「繁昌区」而不是「繁昌」），和身份证/地图上的叫法一致 */
    val counties: List<String>
)

data class ProvinceNode(
    val name: String,
    val cities: List<CityNode>
)

/**
 * 内置地名库。
 *
 * 【数据从哪来】
 * `assets/regions.txt`，每行「省|市|区县」，共 3398 行（31 省 / 362 市 / 约 3000 区县）。
 * 区县字段为空的行表示「这个市本身可以选」，所以点市名就能直接落「芜湖」，
 * 想更细再点进区县。
 *
 * 【为什么是 assets 文本，不是 Kotlin 常量】
 * 三千多条字符串写进一个 Kotlin 文件，会生成一个巨大的 `<clinit>`，
 * JVM 单个方法字节码上限是 64KB，很容易踩线；而且以后补数据就得改源码。
 * 放在 assets 里既没有字节码问题，更新也只是换一个文本文件。
 *
 * 【为什么在 IO 线程读、用 StateFlow 往外给】
 * 86KB 文本、3398 次字符串切分，主线程读会掉帧。
 * 界面第一次拿到的是空列表（选择器显示「正在加载」），读完自动刷新。
 */
@Singleton
class RegionStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _tree = MutableStateFlow<List<ProvinceNode>>(emptyList())
    val tree: StateFlow<List<ProvinceNode>> = _tree

    init {
        // 单例在进程生命周期内只加载这一次，没有取消的必要
        scope.launch {
            runCatching { read() }
                .onSuccess { _tree.value = it }
        }
    }

    private fun read(): List<ProvinceNode> {
        // 用 LinkedHashMap 是为了保留文件里的顺序（省按华北、东北、华东……自然排下来）
        val nested = LinkedHashMap<String, LinkedHashMap<String, MutableList<String>>>()

        context.assets.open(FILE).bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.isBlank()) return@forEach
                val parts = line.split('|')
                if (parts.size < 2) return@forEach
                val province = parts[0]
                val city = parts[1]
                val county = parts.getOrNull(2).orEmpty()
                val cities = nested.getOrPut(province) { LinkedHashMap() }
                val counties = cities.getOrPut(city) { mutableListOf() }
                if (county.isNotEmpty()) counties.add(county)
            }
        }

        return nested.map { (province, cities) ->
            ProvinceNode(
                name = province,
                cities = cities.map { (city, counties) -> CityNode(city, counties) }
            )
        }.sortedBy { province ->
            // 常跑的三个省提到最前，其余保持文件里的顺序（华北、东北、华东……）
            val priority = PREFERRED_PROVINCES.indexOf(province.name)
            if (priority >= 0) priority else PREFERRED_PROVINCES.size
        }
    }

    private companion object {
        const val FILE = "regions.txt"

        /** 安徽（家在这）、湖南、江西——老爸常年跑的三个省，排在选择器最前面 */
        val PREFERRED_PROVINCES = listOf("安徽", "湖南", "江西")
    }
}

/** 搜索结果的一行：可能是市，也可能是区县 */
data class RegionHit(
    val name: String,
    val province: String,
    /** 区县才有意义；市命中的时候等于市名自己 */
    val city: String,
    val isCity: Boolean
) {
    /** 行右侧的小字：「安徽 · 芜湖」 */
    val trail: String get() = if (province == city) province else "$province · $city"
}

/**
 * 全表搜索。
 *
 * 命中规则：省名、市名、区县名任意一个包含关键词都算。
 * 搜「繁昌」→ 繁昌区；搜「芜湖」→ 芜湖市本身 + 它下面所有区县；
 * 搜「安徽」→ 安徽省所有市，方便从省一级往下翻。
 *
 * 最多返回 80 条：再多用户也不会往下翻，列表却要白算一遍。
 */
fun searchRegions(tree: List<ProvinceNode>, raw: String, limit: Int = 80): List<RegionHit> {
    val keyword = raw.trim()
    if (keyword.isEmpty()) return emptyList()
    val result = ArrayList<RegionHit>()

    for (province in tree) {
        val provinceHit = province.name.contains(keyword)
        for (city in province.cities) {
            if (result.size >= limit) return result
            val cityHit = provinceHit || city.name.contains(keyword)
            if (cityHit) {
                result.add(RegionHit(city.name, province.name, city.name, isCity = true))
            }
            for (county in city.counties) {
                if (result.size >= limit) return result
                if (cityHit || county.contains(keyword)) {
                    result.add(RegionHit(county, province.name, city.name, isCity = false))
                }
            }
        }
    }
    return result
}