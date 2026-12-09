package cn.yitang.tripbook.data.sync

/**
 * ============ 什么时候该自动同步 ============
 *
 * 抽成纯函数，因为这里的判断全是「时间 + 开关」，用真机去验要等十几秒一次，
 * 而它恰恰是最容易写出「同步自己触发自己、无限打网络」的地方。
 *
 * 两个触发点：
 * - [AutoSyncTrigger.OPEN]：打开 / 回到 App。距上次同步超过 [FOREGROUND_MIN_GAP_MS] 才拉，
 *   否则来回切一次列表就发一次请求
 * - [AutoSyncTrigger.LOCAL_CHANGE]：库里的账变了。**延迟 [LOCAL_CHANGE_DEBOUNCE_MS] 再传**——
 *   父亲记一趟会连着改日期、填路线、填运费，每次落库都传一遍就是七八次请求
 *
 * 两个「不许」：
 * - 同步刚落库完，Room 会立刻通知「表变了」，那是自己写进去的回声。
 *   这段时间（[SUPPRESS_AFTER_SYNC_MS]）内的变化不触发，否则一台手机自己跟自己同步个没完
 * - 两次自动同步之间至少隔 [LOCAL_CHANGE_MIN_GAP_MS]，防止改一格传一次
 */
internal enum class AutoSyncTrigger {
    /** 打开 App / 从后台回来 */
    OPEN,

    /** 本地账目发生改动 */
    LOCAL_CHANGE
}

internal object AutoSyncPolicy {

    /** 改动之后等这么久没有新改动才传（一次记账会连写好几张表） */
    const val LOCAL_CHANGE_DEBOUNCE_MS = 15_000L

    /** 两次「因为改动」的自动同步之间至少隔这么久 */
    const val LOCAL_CHANGE_MIN_GAP_MS = 20_000L

    /** 同步自己写库的回声要屏蔽的时间窗 */
    const val SUPPRESS_AFTER_SYNC_MS = 8_000L

    /** 回到前台时，上次同步没过这么久就不重复拉 */
    const val FOREGROUND_MIN_GAP_MS = 5 * 60_000L

    /** 自动同步失败后至少隔这么久再试，避免断网时每改一笔打一串请求 */
    const val MIN_RETRY_AFTER_FAILURE_MS = 2 * 60_000L

    /**
     * @param lastSyncAt 上次同步成功/失败的时刻，没同步过传 null
     * @param lastAttemptAt 上一次自动同步「发起」的时刻（不论成败），没发起过传 0
     * @param lastFailureAt 上一次自动同步失败的时刻，没失败过传 0
     * @param suppressUntil 屏蔽窗口的结束时刻，没有传 0
     * @param now 当前时刻，由外面传（同 [RangePreset.toRange] 的理由：测试要能拨表）
     */
    fun shouldSync(
        trigger: AutoSyncTrigger,
        autoSyncEnabled: Boolean,
        configured: Boolean,
        now: Long,
        lastSyncAt: Long?,
        lastAttemptAt: Long,
        lastFailureAt: Long,
        suppressUntil: Long
    ): Boolean {
        if (!autoSyncEnabled || !configured) return false

        // 刚同步完那一小段：账变了也是同步自己写的，不要理
        if (now < suppressUntil) return false

        return when (trigger) {
            AutoSyncTrigger.OPEN -> {
                val last = lastSyncAt ?: return true
                now - last >= FOREGROUND_MIN_GAP_MS
            }

            AutoSyncTrigger.LOCAL_CHANGE -> {
                // 断网时别每改一笔就打一串请求：失败后先冷一会儿
                if (lastFailureAt != 0L && now - lastFailureAt < MIN_RETRY_AFTER_FAILURE_MS) return false
                if (lastAttemptAt == 0L) return true
                now - lastAttemptAt >= LOCAL_CHANGE_MIN_GAP_MS
            }
        }
    }
}
