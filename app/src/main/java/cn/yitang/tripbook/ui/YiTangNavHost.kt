package cn.yitang.tripbook.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cn.yitang.tripbook.ui.settings.SettingsScreen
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

/** 设置页：从列表页右上角齿轮进 */
@Serializable
object SettingsRoute

@Composable
fun YiTangNavHost() {
    // navController 存在 Compose 的 remember 里，屏幕旋转、重组都不会丢
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = TripListRoute
    ) {
        composable<TripListRoute> {
            TripListScreen(
                // 「记一趟」建完记录（未确认）去详情页；点列表里已有的趟，isNew = false
                onOpenTrip = { tripId, isNew ->
                    navController.navigate(TripDetailRoute(tripId = tripId, isNew = isNew))
                },
                onOpenSettings = { navController.navigate(SettingsRoute) }
            )
        }

        composable<TripDetailRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<TripDetailRoute>()
            TripDetailScreen(
                tripId = route.tripId,
                // 返回 / 确定 都由详情页决定：确定要先写库，丢弃要先删库，
                // 都不能先出栈再补刀（页面一退 ViewModel 就被清理，协程会被取消）。
                onBack = { navController.popBackStack() }
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
