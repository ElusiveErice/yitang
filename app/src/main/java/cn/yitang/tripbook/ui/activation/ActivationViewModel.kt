package cn.yitang.tripbook.ui.activation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.yitang.tripbook.data.repository.UserProfileRepository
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
    private val store: ActivationStore,
    private val profile: UserProfileRepository
) : ViewModel() {

    val activated: StateFlow<Boolean?> = store.activated
        .map { it as Boolean? }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var input by mutableStateOf("")
        private set

    /** 用户名。和激活码一起填，一起提交——这一页只该出现一次，别让人以后再找设置 */
    var name by mutableStateOf("")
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

    fun onNameChange(value: String) {
        // 边打边截断，而不是提交时才截：超长时输入框还会继续吃字，看着像没反应
        name = value.take(MAX_NAME_LENGTH)
        if (error != null) error = null
    }

    fun submit() {
        if (checking) return
        // 名字先本地判：激活码是异步校验的，名字空着不该先花一次往返
        if (name.isBlank()) {
            error = "给自己起个名字，记的账上会显示它"
            return
        }
        viewModelScope.launch {
            checking = true
            val ok = store.tryActivate(input)
            if (!ok) {
                checking = false
                error = "激活码不对，再对一遍"
                input = ""
                return@launch
            }
            // 先落名字再放行：activated 一旦变 true 页面就换掉了，
            // 名字要是等下一帧再写，第一趟账可能就记成了「没名字的那台」
            profile.setName(name)
            checking = false
            // 通过后不用手动跳转：activated 变 true，MainActivity 那边自己换页
        }
    }

    private companion object {
        const val MAX_NAME_LENGTH = 12
    }
}
