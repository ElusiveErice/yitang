package cn.yitang.tripbook.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.data.sync.AutoSyncManager
import cn.yitang.tripbook.ui.settings.SettingsViewModel
import cn.yitang.tripbook.ui.theme.YiTangTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /**
     * 主题相关的设置要在整个界面之外读——主题是包着导航图的那一层。
     * 所以这里单独拿一个 Activity 级的实例，和设置页里那个各读各的 DataStore。
     */
    private val settingsViewModel: SettingsViewModel by viewModels()

    /**
     * 自动同步的入口。
     *
     * 【为什么在这里调，而不是 Application.onCreate】
     * Application 只会在进程第一次起来时跑一次；父亲把 App 挂在后台一整天再点开，
     * 进程没死，Application 不会再跑，那就拉不到母亲那台新记的账。
     * onStart 每次回到前台都跑，正好是「他打开 App 了」这个时刻。
     */
    @Inject
    lateinit var autoSync: AutoSyncManager

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val settings by settingsViewModel.state.collectAsStateWithLifecycle()
            YiTangTheme(
                // 没选过（null）就跟随系统
                darkTheme = settings.darkMode ?: isSystemInDarkTheme(),
                largeText = settings.largeText
            ) {
                YiTangNavHost()
            }
        }
    }

    /** 幂等：内部按「距上次同步多久」决定要不要真的发请求，来回切页不会变成连续请求 */
    override fun onStart() {
        super.onStart()
        autoSync.onForeground()
    }
}