package cn.yitang.tripbook.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.ui.settings.SettingsViewModel
import cn.yitang.tripbook.ui.theme.YiTangTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /**
     * 主题相关的设置要在整个界面之外读——主题是包着导航图的那一层。
     * 所以这里单独拿一个 Activity 级的实例，和设置页里那个各读各的 DataStore。
     */
    private val settingsViewModel: SettingsViewModel by viewModels()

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
}