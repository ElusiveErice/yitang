package cn.yitang.tripbook.ui

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.data.sync.AutoSyncManager
import cn.yitang.tripbook.ui.activation.ActivationScreen
import cn.yitang.tripbook.ui.activation.ActivationViewModel
import cn.yitang.tripbook.ui.settings.SettingsViewModel
import cn.yitang.tripbook.ui.theme.DarkBackground
import cn.yitang.tripbook.ui.theme.PageBackground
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
     * 启动校验。
     *
     * 【为什么门开在 Activity 这一层，而不是导航图里一个路由】
     * 放在导航图里，两条路径都会漏：深链、返回栈回退都可能绕过它；
     * 而且没激活时底栏还画着，「设置」点得进去。门必须在导航图**外面**，
     * 未激活时整个界面只有激活页，别的什么都不存在。
     */
    private val activationViewModel: ActivationViewModel by viewModels()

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
            val activated by activationViewModel.activated.collectAsStateWithLifecycle()

            // 实际用哪套主题：没选过（null）就跟随系统
            val dark = settings.darkMode ?: isSystemInDarkTheme()

            val view = LocalView.current

            /*
             * 系统栏图标颜色和窗口底色，都必须跟着「App 正在用的主题」，
             * 而不是「系统的深浅色」。
             *
             * 【为什么光靠 themes.xml 不够】
             * 资源限定符只认系统的夜间模式。而这里可以手动切夜间（系统仍是浅色），
             * 那种情况下 themes.xml 给的仍是浅色那一套：深色页面顶上摆一排黑色时间电量，
             * 看不清。所以运行时要再覆盖一次。enableEdgeToEdge 已经把栏设成透明了，
             * 这里只需要改图标亮暗和窗口底色。
             *
             * 【窗口底色为什么也要改】
             * 换页时 Compose 的过渡会让新旧两页都短暂半透明，露出窗口底色。
             * 底色是白的时候，暗色模式切页面就闪一帧白屏。改成当前主题的底色后，
             * 过渡是「深色到深色」，看不见。
             */
            SideEffect {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                window.setBackgroundDrawable(
                    ColorDrawable((if (dark) DarkBackground else PageBackground).toArgb())
                )
            }

            /*
             * 刚激活完要立刻拉一次。
             *
             * onStart 里那次 onForeground() 发生在「还没激活」的时候，被激活检查直接挡掉了；
             * 激活是同一秒内完成的，不会重新走一遍 onStart。少了这一句，新手机输完码
             * 看到的就是「还没有数据」——父亲会以为账没同步过来，或者以为装错了。
             * 幂等，已激活的启动不会重复发请求（AutoSyncPolicy 那段间隔）。
             */
            LaunchedEffect(activated) {
                if (activated == true) autoSync.onForeground()
            }

            YiTangTheme(
                darkTheme = dark,
                largeText = settings.largeText
            ) {
                when (activated) {
                    // 还没读出来：留一帧空白背景。绝不能先画激活页再跳走，
                    // 那就是「本来好好的，每次开都闪一下要输码」
                    null -> Box(Modifier.fillMaxSize())
                    true -> YiTangNavHost()
                    false -> ActivationScreen(
                        input = activationViewModel.input,
                        name = activationViewModel.name,
                        error = activationViewModel.error,
                        checking = activationViewModel.checking,
                        onInputChange = activationViewModel::onInputChange,
                        onNameChange = activationViewModel::onNameChange,
                        onSubmit = activationViewModel::submit
                    )
                }
            }
        }
    }

    /** 幂等：内部按「距上次同步多久」决定要不要真的发请求，来回切页不会变成连续请求 */
    override fun onStart() {
        super.onStart()
        autoSync.onForeground()
    }
}