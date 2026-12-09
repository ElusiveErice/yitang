package cn.yitang.tripbook.data.sync

import cn.yitang.tripbook.data.local.AppDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 混合逻辑时钟（v10）—— 给每条改动盖一个「一定比上一条晚」的时间戳。
 *
 * 【为什么不直接用 System.currentTimeMillis()】
 * 因为两台手机的时间不是同一个时间。父亲那台慢 3 分钟、母亲那台快 2 分钟，
 * 合并时「谁后改的」就会判反：明明是刚记的一笔，因为手机时间落后，被判成旧版本丢掉。
 * 而它丢掉的恰好是用户刚按下保存的那一笔，最难解释。
 *
 * 【做法】
 * 时间戳 = max(当前系统时间, 上一次发出去的时间戳 + 1)。
 * - 手机时间正常往前走 → 就是真实时间，语义不变；
 * - 手机时间往回跳（改系统时间、时区、开机后没对时）→ 退化成「逻辑时钟」，每次 +1 毫秒，
 *   保证严格递增，最坏是慢一点点，永远不会倒退。
 *
 * 【进程重启怎么办】
 * 内存里的 last 会清零。所以第一次使用时先读一次库里的 max(updatedAt) 当基准，
 * 保证重启后发出去的号也不会比已经写进库的号小。
 *
 * 【为什么是「盖一次号」而不是「每行自己算」】
 * 同一次用户动作（比如删一段 + 重排后面所有段）落在好几行上，
 * 必须用同一个戳，否则合并时对面会看到「第 3 段变了但第 2 段没变」这种半截状态。
 */
@Singleton
class HybridClock @Inject constructor(
    private val database: AppDatabase
) {

    private val last = AtomicLong(Long.MIN_VALUE)
    private val initLock = Mutex()
    private var primed = false

    /** 取下一个时间戳。严格递增，并且不小于库里已有的任何一个戳 */
    suspend fun now(): Long {
        if (!primed) {
            initLock.withLock {
                if (!primed) {
                    last.set(maxOf(System.currentTimeMillis(), database.tripDao().maxUpdatedAt()))
                    primed = true
                }
            }
        }
        while (true) {
            val current = last.get()
            val candidate = maxOf(System.currentTimeMillis(), current + 1)
            if (last.compareAndSet(current, candidate)) return candidate
        }
    }
}
