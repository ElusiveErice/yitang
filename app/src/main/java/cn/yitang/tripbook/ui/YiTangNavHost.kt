package cn.yitang.tripbook.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cn.yitang.tripbook.ui.conflict.ConflictScreen
import cn.yitang.tripbook.ui.export.ExportScreen
import cn.yitang.tripbook.ui.settings.SettingsScreen
import cn.yitang.tripbook.ui.stats.StatsScreen
import cn.yitang.tripbook.ui.trip.TripDetailScreen
import cn.yitang.tripbook.ui.trip.TripListScreen
import kotlinx.serialization.Serializable

/**
 * ============ 类型安全路由 ============
 *
 * 【老写法 vs 新写法】
 * 老写法：navigate("detail/$tripId")，页面里再从 arguments 包捞 "tripId" 字符串。
 *         拼错一个字母、参数类型对不上，编译器完全不管，运行时才崩。
 * 新写法：路由就是一个 @Serializable 的类/对象，参数就是类的字段。
 *         navigate(TripDetailRoute(tripId = 12))，类型不对直接编译报错。
 *
 * 【tripId 是怎么从导航传到 ViewModel 的？这是全项目最容易晕的一处】
 *
 *   1. 这里 navigate(TripDetailRoute(tripId = 12))
 *   2. NavHost 按类型找到对应的 composable<TripDetailRoute> 块
 *   3. Navigation 会把路由类拆成 key-value，塞进这个页面的 SavedStateHandle
 *      → 于是 SavedStateHandle 里就有 "tripId" = 12L
 *   4. TripDetailViewModel 构造函数声明了 savedStateHandle: SavedStateHandle，
 *      Hilt 自动注入这一份，ViewModel 里就能读到 tripId
 *
 *   所以 TripDetailScreen 调用时**没有传 tripId**，
 *   但 TripDetailViewModel 里却能拿到它——不是魔法，是第 3 步的自动塞参数。
 *   这也是为什么字段名必须写成 "tripId"，且类型必须是 Long（和路由类一致）。
 *
 * 【v6：只剩两个页面】
 * 原来有「列表 / 编辑 / 详情」三个页面，编辑和详情职责重叠：
 * 看的时候不能改，改的时候又看不到账。
 * 现在编辑能力全部并进详情页（改日期、弹窗改分段、弹窗记支出），
 * 记一趟 = 先插一条空记录，然后进详情页边看边填。
 *
 * 【v18：主页面改用底栏导航】
 * 之前设置是从列表右上角齿轮「压栈」进去的，等于把设置当成列表的子页面。
 * 可设置和列表是平级的两件事，以后还要加统计——三四个平级页面挂在底栏上，
 * 用户不用记「东西藏在哪个齿轮里」，也省掉了每次进出都走一遍返回栈。
 * 详情仍然压栈、并让底栏消失：跑一趟的详情是「深入」，不是并列。
 */

@Serializable
object TripListRoute

/**
 * [isNew] = true 表示「刚点记一趟进来的」，这一趟还没点确定。
 *
 * 为什么要把这个信息一路传到详情页，而不是在详情页自己猜：
 * 「新建」和「编辑」在返回时的规则完全不同——
 * 新建没点确定就退出 = 整趟丢掉；编辑退出 = 什么都不丢。
 * 猜（比如「没有分段就算新建」）会猜错：用户可能就是想先加一笔支出。
 */
@Serializable
data class TripDetailRoute(val tripId: Long, val isNew: Boolean = false)

/** 设置页：底栏第三个 tab */
@Serializable
object SettingsRoute

/**
 * 疑似重复：从设置页压栈进来的子页面，不是底栏 tab。
 *
 * 不占 tab 的理由：它不是日常要看的账，是「同步之后偶尔需要挑一次」的收尾动作。
 * 占一格底栏，等于每次打开 App 都提醒一遍「这里可能有事」。
 */
@Serializable
object ConflictRoute

/**
 * 导出 Excel：同样从设置页压栈进来。
 *
 * 它做的是「一次性取数据带出去」，不是日常记账路径，
 * 所以和疑似重复一样不占底栏。
 */
@Serializable
object ExportRoute

/** 统计页：底栏中间那一格 */
@Serializable
object StatsRoute

@Composable
fun YiTangNavHost() {
    // navController 存在 Compose 的 remember 里，屏幕旋转、重组都不会丢
    val navController = rememberNavController()

    // 底栏那个红点。放在这一层而不是设置页里：设置页没打开时红点也得在
    val badgeViewModel: ConflictBadgeViewModel = hiltViewModel()
    val conflictCount by badgeViewModel.count.collectAsStateWithLifecycle()

    // 当前停在哪个页面。底栏要知道「现在亮哪一项」，也要知道「该不该出现」
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    // 只在三个主页面显示底栏。进详情页时整屏让出去——
    // 详情页底下是「删除这一趟」这类动作，再压一条导航栏会挤，也容易误触
    val showBottomBar = destination == null ||
        destination.hasRoute<TripListRoute>() ||
        destination.hasRoute<StatsRoute>() ||
        destination.hasRoute<SettingsRoute>()

    // 用 Column 而不是再套一层 Scaffold：底栏自己会处理系统导航条的留白，
    // NavHost 用 weight 占掉剩下的高度，页面就自然不会被底栏盖住
    Column(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = TripListRoute,
            modifier = Modifier.weight(1f),
            /*
             * 页面过渡。
             *
             * 【为什么要显式写这两个】
             * Navigation 默认是 700ms 的交叉淡入淡出。700ms 里新旧两页都是半透明，
             * 底下的窗口底色透上来，视觉上就是「切页先闪一下」；两页的文字还会叠在一起。
             * 缩短到 180ms 后，切换变干脆，看不出重叠。
             * 只做淡入淡出、不加位移：底栏切 tab 时左右滑会暗示「有方向」，
             * 但这三个 tab 是平级的，滑动反而误导。
             */
            enterTransition = { fadeIn(tween(180)) },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(180)) },
            popExitTransition = { fadeOut(tween(120)) }
        ) {
            composable<TripListRoute> {
                TripListScreen(
                    // 「记一趟」建完记录（未确认）去详情页；点列表里已有的趟，isNew = false
                    onOpenTrip = { tripId, isNew ->
                        navController.navigate(TripDetailRoute(tripId = tripId, isNew = isNew))
                    }
                )
            }

            composable<TripDetailRoute> { tripBackStackEntry ->
                val route = tripBackStackEntry.toRoute<TripDetailRoute>()
                TripDetailScreen(
                    tripId = route.tripId,
                    // 返回 / 确定 都由详情页决定：确定要先写库，丢弃要先删库，
                    // 都不能先出栈再补刀（页面一退 ViewModel 就被清理，协程会被取消）。
                    onBack = { navController.popBackStack() }
                )
            }

            composable<SettingsRoute> {
                SettingsScreen(
                    onOpenConflicts = { navController.navigate(ConflictRoute) },
                    onOpenExport = { navController.navigate(ExportRoute) }
                )
            }

            composable<ConflictRoute> {
                ConflictScreen(onBack = { navController.popBackStack() })
            }

            composable<ExportRoute> {
                ExportScreen(onBack = { navController.popBackStack() })
            }

            composable<StatsRoute> {
                StatsScreen()
            }
        }

        if (showBottomBar) {
            // 默认的选中指示块取 secondaryContainer，这套主题里没定它，会落回 M3 的淡紫——
            // 全 App 只有蓝、红、绿三种颜色，底栏突然冒一块紫就很跳。显式改成主色的浅色版
            val itemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                // 用主色的半透明版而不是 primaryContainer：
                // 亮色下 Blue50 还行，暗色下 Blue900 会变成一块饱和蓝，比列表还抢眼。
                // 半透明叠在底栏底色上，两种主题都会自然淡下去
                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = destination == null || destination.hasRoute<TripListRoute>(),
                    onClick = { navController.switchTab(TripListRoute) },
                    icon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.List,
                            contentDescription = null
                        )
                    },
                    label = { Text("账本") },
                    colors = itemColors
                )
                // 中间这一格是统计：从「看过账」到「看总数」，是同一件事的两个角度
                NavigationBarItem(
                    selected = destination?.hasRoute<StatsRoute>() == true,
                    onClick = { navController.switchTab(StatsRoute) },
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.BarChart,
                            contentDescription = null
                        )
                    },
                    label = { Text("统计") },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = destination?.hasRoute<SettingsRoute>() == true,
                    onClick = { navController.switchTab(SettingsRoute) },
                    icon = {
                        /*
                         * 有疑似重复没处理时挂个红点。
                         *
                         * 用 BadgedBox 而不是自己画一个圆：它在图标右上角对齐、
                         * 也处理了「图标本身有留白」的偏移，自己算容易压住齿轮的齿。
                         * 不给 Badge 传数字——底栏图标很小，两位数就挤出去了，
                         * 「有几个」这件事进设置页能看到原文。
                         */
                        BadgedBox(
                            badge = {
                                if (conflictCount > 0) {
                                    Badge(containerColor = MaterialTheme.colorScheme.error)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = null
                            )
                        }
                    },
                    label = { Text("设置") },
                    colors = itemColors
                )
            }
        }
    }
}

/**
 * 切 tab 的标准三步，缺一步就会出问题：
 *  - popUpTo(起点) + saveState：离开的 tab 整个出栈，但状态存下来，
 *    否则点几次底栏，返回栈里就叠几个列表页，按返回要按好几下才退出 App
 *  - launchSingleTop：连点同一个 tab 不会又压一层
 *  - restoreState：切回来时列表滚动位置、展开状态还在原地
 */
private fun <T : Any> NavHostController.switchTab(route: T) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}