package cn.yitang.tripbook.ui.activation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.settings.ActivationStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 激活页的 ViewModel。
 *
 * `activated` 是三态，这个细节很重要：
 *   null  = 还没读出来（DataStore 是异步的）
 *   false = 没激活，显示激活页
 *   true  = 已激活，正常进 App
 *
 * 用 null 而不是默认 false，是为了避免「已经激活的人每次冷启动都闪一下激活页」。
 * 那一闪虽然只有几十毫秒，但看着像是要重新输码，很吓人。
 */
@HiltViewModel
class ActivationViewModel @Inject constructor(
    private val store: ActivationStore
) : ViewModel() {

    val activated: StateFlow<Boolean?> = store.activated
        .map { it as Boolean? }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var input by mutableStateOf("")
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var checking by mutableStateOf(false)
        private set

    fun onInputChange(value: String) {
        input = value
        // 一动输入就清掉上一条错误：蓝色错误字挂在那儿，人会以为改了也没用
        if (error != null) error = null
    }

    fun submit() {
        if (checking) return
        viewModelScope.launch {
            checking = true
            val ok = store.tryActivate(input)
            checking = false
            if (!ok) {
                error = "激活码不对，再对一遍"
                input = ""
            }
            // 通过后不用手动跳转：activated 变 true，MainActivity 那边自己换页
        }
    }
}
