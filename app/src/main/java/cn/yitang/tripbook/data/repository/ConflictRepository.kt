package cn.yitang.tripbook.data.repository

import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.IgnoredPair
import cn.yitang.tripbook.data.local.model.TripWithDetails
import cn.yitang.tripbook.data.settings.DeviceStore
import cn.yitang.tripbook.data.sync.ConflictDetector
import cn.yitang.tripbook.data.sync.HybridClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 疑似重复：查出来、并记住人的结论 ============
 *
 * 判重的规则在 [ConflictDetector]（纯函数、可单测），
 * 这里只做三件事：把库读成候选、把 uuid 还原成完整的趟、把人的选择写进库。
 *
 * 【为什么不用一张「冲突表」存冲突本身】
 * 冲突是**推导出来**的，不是事实：改个日期、删掉一条，冲突就没了。
 * 一旦把冲突存成行，就得在每次改账、每次同步之后记得去维护那张表——
 * 漏一处，界面上就会挂着一张点不掉的旧卡片。每次从库里现算，永远和数据一致。
 *
 * 【为什么「都留着」要进库、还要参与同步】
 * 见 [IgnoredPair]：结论成对、跨设备，一台点过另一台不该再问。
 */
@Singleton
class ConflictRepository @Inject constructor(
    private val database: AppDatabase,
    private val clock: HybridClock,
    private val deviceStore: DeviceStore,
    private val userProfile: UserProfileRepository
) {

    /**
     * 一对疑似重复，外加「哪一条是谁记的」。
     *
     * 界面要拿它说人话：「这条是张三记的」。
     * originDevice 只是一个 uuid，用户看不懂，翻成名字放在这一层做——
     * 名字来自 `devices` 表（随快照同步），查不到才退回「另一台手机」。
     */
    data class ConflictGroup(
        val key: String,
        val first: TripWithDetails,
        val second: TripWithDetails,
        /** 已经翻好的名字，可以直接显示 */
        val firstOwner: String,
        val secondOwner: String
    )

    /**
     * observeTrips() 已经过滤掉软删除和未确认的草稿，
     * 拿它当候选天然就满足「只有看得见的趟才可能重复」。
     */
    fun observe(): Flow<List<ConflictGroup>> = flow {
        val myDevice = deviceStore.deviceId()
        // 本机名字还没落库时先补一行：否则自己记的那条也会显示成「另一台手机」
        userProfile.ensureSelf()
        emitAll(
            combine(
                database.tripDao().observeTrips(),
                database.tripDao().observeIgnoredPairs(),
                userProfile.observeNames()
            ) { trips, ignored, names ->
                val byUuid = trips.associateBy { it.trip.uuid }
                val candidates = trips.map {
                    ConflictDetector.Candidate(
                        uuid = it.trip.uuid,
                        originDevice = it.trip.originDevice,
                        departDate = it.trip.departDate,
                        returnDate = it.trip.returnDate
                    )
                }
                val ignoredKeys = ignored.mapTo(HashSet()) { "${it.uuidA}#${it.uuidB}" }

                ConflictDetector.find(candidates, ignoredKeys).mapNotNull { pair ->
                    val first = byUuid[pair.first] ?: return@mapNotNull null
                    val second = byUuid[pair.second] ?: return@mapNotNull null
                    ConflictGroup(
                        key = pair.key,
                        first = first,
                        second = second,
                        firstOwner = ownerLabel(first.trip.originDevice, myDevice, names),
                        secondOwner = ownerLabel(second.trip.originDevice, myDevice, names)
                    )
                }
            }
        )
    }

    /**
     * originDevice → 人话。
     *
     * 三种情况，顺序不能换：
     *  1. 本机 —— 用本机现在的名字（改名后立刻跟着变）
     *  2. 空 / legacy —— v10 之前记的，那时候账里根本没有出处
     *  3. 别的机器 —— 查名字表；没查到时说「另一台手机」，
     *     这是「对方还没同步过名字」时的诚实说法，不编一个名字出来
     */
    private fun ownerLabel(originDevice: String, myDevice: String, names: Map<String, String>): String =
        when {
            originDevice == myDevice -> names[myDevice]?.takeIf { it.isNotBlank() } ?: "我"
            originDevice.isBlank() || originDevice == ConflictDetector.UNKNOWN_DEVICE -> "老版本记的"
            else -> names[originDevice]?.takeIf { it.isNotBlank() } ?: "另一台手机"
        }

    /**
     * 「留这条」：把另一条软删除。
     *
     * 为什么用软删除而不是物理删：走的和用户手删同一套路径——
     * 进「最近删除」30 天，点错了能捞回来；对面下次同步看到的是「被删了」，
     * 而不是「本机少了一条，赶紧补回来」。
     */
    suspend fun keepOnly(keepUuid: String, dropUuid: String) {
        if (keepUuid == dropUuid) return
        database.tripDao().softDeleteTripByUuid(uuid = dropUuid, timestamp = clock.now())
    }

    /**
     * 「都留着」：记下这一对，以后不再问。
     *
     * 用同一个 [HybridClock] 的时间戳，是为了和写账用同一把尺子——
     * 这个时间只用于排查和排序，不参与快照合并（见 SyncIgnoredPair）。
     */
    suspend fun keepBoth(one: String, other: String) {
        if (one == other) return
        val (a, b) = IgnoredPair.ordered(one, other)
        database.tripDao().insertIgnoredPair(IgnoredPair(uuidA = a, uuidB = b, createdAt = clock.now()))
    }
}
