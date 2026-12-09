package cn.yitang.tripbook.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.repository.ConflictRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * 底栏上那个红点：有几对疑似重复没处理。
 *
 * 【为什么放在导航这一层，而不是塞进设置页的 ViewModel】
 * 红点长在底栏上，而底栏在设置页之外——设置页没打开时也得显示。
 * 它只依赖 `ConflictRepository.observe()`（从库里现算），
 * 所以设置页和底栏各拿一份 ViewModel 也不会打架，读的是同一份真相。
 *
 * 【为什么只取数量】
 * 红点不需要知道「哪两条重复」，只需要知道「有没有」。点进设置页才去列细节。
 */
@HiltViewModel
class ConflictBadgeViewModel @Inject constructor(
    conflicts: ConflictRepository
) : ViewModel() {

    val count: StateFlow<Int> = conflicts.observe()
        .map { it.size }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0
        )
}
