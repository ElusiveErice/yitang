package cn.yitang.tripbook.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import cn.yitang.tripbook.ui.trip.TripDetailScreen
import cn.yitang.tripbook.ui.trip.TripEditScreen
import cn.yitang.tripbook.ui.trip.TripListScreen
import kotlinx.serialization.Serializable

/**
 * ============ 类型安全路由 ============
 *
 * 【老写法 vs 新写法】
 * 老写法：navigate("edit/$tripId")，页面里再从 arguments 包捞 "tripId" 字符串。
 *         拼错一个字母、参数类型对不上，编译器完全不管，运行时才崩。
 * 新写法：路由就是一个 @Serializable 的类/对象，参数就是类的字段。
 *         navigate(TripEditRoute(tripId = 12))，类型不对直接编译报错。
 *
 * 【tripId 是怎么从导航传到 ViewModel 的？这是全项目最容易晕的一处】
 *
 *   1. 这里 navigate(TripEditRoute(tripId = 12))
 *   2. NavHost 按类型找到对应的 composable<TripEditRoute> 块
 *   3. Navigation 会把路由类拆成 key-value，塞进这个页面的 SavedStateHandle
 *      → 于是 SavedStateHandle 里就有 "tripId" = 12L
 *   4. TripEditViewModel 构造函数声明了 savedStateHandle: SavedStateHandle，
 *      Hilt 自动注入这一份，ViewModel 里就能读到 tripId
 *
 *   所以你会看到 TripEditScreen 调用时**没有传 tripId**，
 *   但 TripEditViewModel 里却能拿到它——不是魔法，是第 3 步的自动塞参数。
 *   这也是为什么字段名必须写成 "tripId"，且类型必须是 Long（和路由类一致）。
 */
@Serializable
object TripListRoute

/** tripId = 0 表示「新建一趟」；这就是 edit 页面同时承担新建和编辑的原因 */
@Serializable
data class TripEditRoute(val tripId: Long = 0L)

@Serializable
data class TripDetailRoute(val tripId: Long)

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
                // 点「记一趟」→ 去编辑页，tripId = 0
                onAddTrip = { navController.navigate(TripEditRoute(tripId = 0L)) },
                // 点某一条 → 去详情页，带上真实 id
                onOpenTrip = { tripId -> navController.navigate(TripDetailRoute(tripId = tripId)) }
            )
        }

        composable<TripEditRoute> { backStackEntry ->
            // toRoute() 把导航参数还原成 TripEditRoute 对象。
            // 这里其实没用到 route 变量（ViewModel 自己从 SavedStateHandle 拿），
            // 保留是为了让代码意图明显：这一屏对应哪个路由。
            val route = backStackEntry.toRoute<TripEditRoute>()
            TripEditScreen(
                // 左上角返回 = 出栈；不保存
                onBack = { navController.popBackStack() },
                // 保存成功 = 出栈回到上一页。
                // 注意：从详情页点「编辑」进来的话，出栈回到的是详情页，
                // 而详情页的数据本身是 Flow 观察数据库的，所以会自动刷新成最新值。
                onSaved = { navController.popBackStack() }
            )
        }

        composable<TripDetailRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<TripDetailRoute>()
            TripDetailScreen(
                // 详情页是只读展示，直接通过参数把 id 传进 Composable，
                // 再由 Composable 交给 ViewModel 的工厂——和编辑页的 SavedStateHandle 是两条路，
                // 效果一样，这里写法更直白。
                tripId = route.tripId,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(TripEditRoute(tripId = route.tripId)) }
            )
        }
    }
}