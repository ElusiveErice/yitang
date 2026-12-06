package cn.yitang.tripbook.ui.trip

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.repository.TripRepository
import cn.yitang.tripbook.domain.ProfitCalculator
import cn.yitang.tripbook.domain.TripMoney
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TripDetailUiState(
    val loading: Boolean = true,
    val detail: TripWithDetails? = null,
    val money: TripMoney? = null
)

@HiltViewModel
class TripDetailViewModel @Inject constructor(
    private val repository: TripRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val tripId: Long = savedStateHandle.get<Long>("tripId") ?: 0L

    val state: StateFlow<TripDetailUiState> = repository.observeTrip(tripId)
        .map { detail ->
            if (detail == null) {
                TripDetailUiState(loading = false, detail = null, money = null)
            } else {
                TripDetailUiState(
                    loading = false,
                    detail = detail,
                    money = ProfitCalculator.compute(
                        segments = detail.orderedSegments(),
                        expenses = detail.expenses
                    )
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = TripDetailUiState()
        )

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.softDelete(tripId)
            onDeleted()
        }
    }
}