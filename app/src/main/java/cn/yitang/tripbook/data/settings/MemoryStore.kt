package cn.yitang.tripbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 使用习惯记忆：常用城市、常装货物。
 *
 * 【为什么放 DataStore 而不是 Room】
 * DataStore 就是「几个键值对」。为两条几十字节的字符串再开一张表、
 * 再写一版 Migration，代价远大于收益。
 * 这类数据也不参与任何 SQL 统计，不需要事务，不需要查询。
 *
 * 【城市和货物为什么排序规则不一样】
 * 城市用的是**最近**（LRU）：司机这阵子跑哪条线，哪几个城市就该排前面，
 * 上个月跑的可乐、这个月跑的长沙，用户希望先看到长沙。
 * 货物用的是**次数**：常年装大米的车，就算这趟装了棉花，
 * 下次还是想先看到「大米」——这是「常装」而不是「最近装」。
 */
@Singleton
class MemoryStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /** 最近选过的城市，最新的在最前 */
    val recentCities: Flow<List<String>> =
        context.memoryDataStore.data.map { it.decodeNames(KEY_CITIES) }

    /** 装得最多的货物，按次数从多到少 */
    val recentCargos: Flow<List<String>> =
        context.memoryDataStore.data.map { it.decodeRanked(KEY_CARGOS) }

    suspend fun rememberCity(city: String) {
        val name = city.trim()
        if (name.isEmpty()) return
        context.memoryDataStore.edit { prefs ->
            val rest = prefs[KEY_CITIES].orEmpty()
                .split(SEPARATOR)
                .filter { it.isNotBlank() && it != name }
            // 新的放最前，只留 LIMIT 个
            prefs[KEY_CITIES] = (listOf(name) + rest).take(LIMIT).joinToString(SEPARATOR)
        }
    }

    /** 货物计数 +1，然后按次数重排。次数一样时保持原来的先后（次数多的先写进去） */
    suspend fun rememberCargo(cargo: String) {
        val name = cargo.trim()
        if (name.isEmpty()) return
        context.memoryDataStore.edit { prefs ->
            val counts = prefs[KEY_CARGOS].orEmpty().decodeCounts().toMutableMap()
            counts[name] = (counts[name] ?: 0) + 1
            val ordered = counts.entries
                .sortedByDescending { it.value }
                .take(LIMIT)
            prefs[KEY_CARGOS] = ordered.joinToString(SEPARATOR) { "${it.key}$COUNT_SEPARATOR${it.value}" }
        }
    }
}

/** 最多记这么多个。城市会全量显示在「常用」里，货物只取前几个 */
private const val LIMIT = 12

/** 条目之间用不可见字符分隔：城市名里不可能出现 U+0001，不会和用户输入冲突 */
private const val SEPARATOR = "\u0001"

/** 条目内部「名字 和 次数」之间的分隔 */
private const val COUNT_SEPARATOR = "\u0002"

private val Context.memoryDataStore by preferencesDataStore(name = "usage_memory")

private val KEY_CITIES = stringPreferencesKey("recent_cities")
private val KEY_CARGOS = stringPreferencesKey("cargo_counts")

private fun Preferences.decodeNames(key: Preferences.Key<String>): List<String> =
    this[key].orEmpty().split(SEPARATOR).filter { it.isNotBlank() }

/** 旧格式（只有名字没有次数）也能读：解出来就是 0 次 */
private fun String.decodeCounts(): Map<String, Int> =
    split(SEPARATOR)
        .filter { it.isNotBlank() }
        .associate { entry ->
            val parts = entry.split(COUNT_SEPARATOR)
            val name = parts[0]
            val count = parts.getOrNull(1)?.toIntOrNull() ?: 0
            name to count
        }

private fun Preferences.decodeRanked(key: Preferences.Key<String>): List<String> =
    this[key].orEmpty().decodeCounts().entries
        .sortedByDescending { it.value }
        .map { it.key }