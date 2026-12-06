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
 * 使用习惯记忆：常用城市、常用货物。
 *
 * 【为什么放 DataStore 而不是 Room】
 * DataStore 就是「几个键值对」。为两条几十字节的字符串再开一张表、
 * 再写一版 Migration，代价远大于收益。
 * 这类数据也不参与任何 SQL 统计，不需要事务，不需要查询。
 *
 * 【为什么只记「最近用过的」，不记「被用了多少次」】
 * 司机跑的是固定几条线：芜湖—长沙、芜湖—常德这种。
 * 最近用过的前 10 个就覆盖了九成情况，多记一个计数字段只会让排序
 * 变成「上周常用但现在不用的」排在前面。
 *
 * 【排序规则】
 * 最新的排最前（LRU）。用户点了「长沙」，它就跳到第一个，
 * 下次再记长沙依然在第一个。
 */
@Singleton
class MemoryStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val recentCities: Flow<List<String>> =
        context.memoryDataStore.data.map { it.decodeLike(KEY_CITIES) }

    val recentCargos: Flow<List<String>> =
        context.memoryDataStore.data.map { it.decodeLike(KEY_CARGOS) }

    suspend fun rememberCity(city: String) = remember(KEY_CITIES, city)

    suspend fun rememberCargo(cargo: String) = remember(KEY_CARGOS, cargo)

    private suspend fun remember(key: Preferences.Key<String>, value: String) {
        val name = value.trim()
        if (name.isEmpty()) return
        context.memoryDataStore.edit { prefs ->
            val rest = prefs[key].orEmpty()
                .split(SEPARATOR)
                .filter { it.isNotBlank() && it != name }
            // 新的放最前，只留 LIMIT 个
            prefs[key] = (listOf(name) + rest).take(LIMIT).joinToString(SEPARATOR)
        }
    }
}

private const val LIMIT = 12

/** 用不可见字符分隔：城市名里不可能出现 U+0001，不会和用户输入冲突 */
private const val SEPARATOR = "\u0001"

private val Context.memoryDataStore by preferencesDataStore(name = "usage_memory")

private val KEY_CITIES = stringPreferencesKey("recent_cities")
private val KEY_CARGOS = stringPreferencesKey("recent_cargos")

private fun Preferences.decodeLike(key: Preferences.Key<String>): List<String> =
    this[key].orEmpty().split(SEPARATOR).filter { it.isNotBlank() }