package cn.yitang.tripbook.ui.export

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.export.ExportException
import cn.yitang.tripbook.data.export.ExportRange
import cn.yitang.tripbook.data.export.ExportRepository
import cn.yitang.tripbook.data.export.RangePreset
import cn.yitang.tripbook.data.export.defaultExportFileName
import cn.yitang.tripbook.data.export.toRange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * 导出页的状态。
 *
 * 【count 为什么可空】
 * null = 还在数，0 = 数完了确实没有。两者在界面上给的话不一样：
 * 前者显示「正在统计…」，后者显示「这段时间没有记录」并把导出按钮点灰。
 * 用一个 0 同时代表这两种意思，就会出现「刚进页面就报没有记录」的闪一下。
 */
data class ExportUiState(
    val preset: RangePreset = RangePreset.THIS_MONTH,
    val range: ExportRange,
    val customFrom: LocalDate,
    val customTo: LocalDate,
    val count: Int? = null,
    val exporting: Boolean = false,
    val error: String? = null,
    val result: ExportRepository.ExportResult? = null
) {
    val fileName: String get() = defaultExportFileName(range)

    /** 自定义区间是反的（开始晚于结束）时不允许导出 */
    val rangeValid: Boolean get() = !customFrom.isAfter(customTo)

    val canExport: Boolean get() = !exporting && rangeValid && count != null && (count ?: 0) > 0
}

@HiltViewModel
class ExportViewModel @Inject constructor(
    private val repository: ExportRepository
) : ViewModel() {

    private val today: LocalDate = LocalDate.now()
    private val thisMonth = RangePreset.THIS_MONTH.toRange(today)!!

    private val _state = MutableStateFlow(
        ExportUiState(
            range = thisMonth,
            customFrom = thisMonth.from,
            customTo = thisMonth.to
        )
    )
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    init {
        refreshCount()
    }

    fun selectPreset(preset: RangePreset) {
        val current = _state.value
        // 切到「自定义」时沿用当前区间当起点，省得用户从空白开始挑
        val range = if (preset == RangePreset.CUSTOM) {
            ExportRange(current.customFrom, current.customTo)
        } else {
            preset.toRange(today) ?: return
        }
        _state.value = current.copy(preset = preset, range = range, count = null)
        refreshCount()
    }

    fun setCustomFrom(date: LocalDate) {
        val current = _state.value
        val valid = !date.isAfter(current.customTo)
        _state.value = current.copy(
            preset = RangePreset.CUSTOM,
            customFrom = date,
            // 反了就先不动实际区间：让界面报错，而不是偷偷把区间夹到一个「看起来能用」的值
            range = if (valid) ExportRange(date, current.customTo) else current.range,
            count = if (valid) null else current.count
        )
        if (valid) refreshCount()
    }

    fun setCustomTo(date: LocalDate) {
        val current = _state.value
        val valid = !current.customFrom.isAfter(date)
        _state.value = current.copy(
            preset = RangePreset.CUSTOM,
            customTo = date,
            range = if (valid) ExportRange(current.customFrom, date) else current.range,
            count = if (valid) null else current.count
        )
        if (valid) refreshCount()
    }

    private fun refreshCount() {
        val range = _state.value.range
        viewModelScope.launch {
            val count = runCatching { repository.countTrips(range) }.getOrDefault(0)
            // 期间用户可能又换了区间：只有还是同一个区间才写回，否则会被旧结果盖掉
            if (_state.value.range == range) {
                _state.value = _state.value.copy(count = count)
            }
        }
    }

    /**
     * 真正写文件。uri 由系统文件选择器给，Ui 层拿到之后调这里。
     *
     * 【为什么不在这里自己拼一个路径】
     * Android 10 以后不能随便往公共目录写；让用户自己选位置（下载、微信、网盘都在里面），
     * 既不违反存储策略，也顺手解决「导出完怎么发出去」。
     */
    fun export(uri: Uri) {
        val state = _state.value
        if (state.exporting || !state.rangeValid) return
        _state.value = state.copy(exporting = true, error = null)
        viewModelScope.launch {
            val outcome = runCatching { repository.exportTo(uri, state.range) }
            _state.value = _state.value.copy(
                exporting = false,
                result = outcome.getOrNull(),
                error = outcome.exceptionOrNull()?.let { e ->
                    (e as? ExportException)?.message ?: "导出失败：${e.message ?: "未知原因"}"
                }
            )
        }
    }

    fun consumeResult() {
        _state.value = _state.value.copy(result = null)
    }

    fun consumeError() {
        _state.value = _state.value.copy(error = null)
    }
}
