package cn.yitang.tripbook.ui.conflict

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.repository.ConflictRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 疑似重复页的 ViewModel。
 *
 * 【为什么这里没有「刷新」按钮】
 * 列表来自数据库的 Flow：删掉一条、记住一对，Room 自己会推新结果，
 * 卡片当场就该少一张。加刷新按钮只会让人以为「点了才有用」。
 *
 * 【为什么动作方法都收整个 group】
 * 「留这条」在界面上的意思是「留上面那条」，不是「删某个 uuid」。
 * 让界面自己去拆 uuid、再决定删哪一条，是最容易删反的一种写法。
 */
@HiltViewModel
class ConflictViewModel @Inject constructor(
    private val repository: ConflictRepository
) : ViewModel() {

    val groups: StateFlow<List<ConflictGroupUi>> = repository.observe()
        .map { list -> list.map { it.toUi() } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    /** 留上面那条，删下面那条 */
    fun keepFirst(group: ConflictGroupUi) {
        viewModelScope.launch {
            repository.keepOnly(keepUuid = group.first.uuid, dropUuid = group.second.uuid)
        }
    }

    /** 留下面那条，删上面那条 */
    fun keepSecond(group: ConflictGroupUi) {
        viewModelScope.launch {
            repository.keepOnly(keepUuid = group.second.uuid, dropUuid = group.first.uuid)
        }
    }

    /** 两条都留着，并且以后不再问这一对 */
    fun keepBoth(group: ConflictGroupUi) {
        viewModelScope.launch {
            repository.keepBoth(group.first.uuid, group.second.uuid)
        }
    }
}
