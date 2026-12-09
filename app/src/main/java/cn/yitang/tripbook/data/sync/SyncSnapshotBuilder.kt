package cn.yitang.tripbook.data.sync

import cn.yitang.tripbook.data.local.dao.TripDao
import cn.yitang.tripbook.data.settings.DeviceStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 把本机数据库拍成一张快照 ============
 *
 * 只做一件事：查库、翻译、打包。不碰网络，也不判断「要不要同步」——
 * 后者是编排层的事（先拉、再合、再决定传不传），
 * 这里必须是一个纯粹、可重复的读操作：同样的库拍两次，结果必须逐字节相同，
 * 否则「这次同步什么都没变」这个判断永远不成立。
 */
@Singleton
class SyncSnapshotBuilder @Inject constructor(
    private val dao: TripDao,
    private val deviceStore: DeviceStore
) {

    suspend fun build(generatedAt: Long): SyncSnapshot {
        val deviceId = deviceStore.deviceId()
        // 未点「确定」的草稿不出去：它在父亲那台上本来就不该存在，
        // 传出去会让母亲的列表凭空多出一条只填了日期的空趟
        val trips = dao.allTripsForSync()
            .filter { it.trip.confirmed }
            .map { it.toSyncTrip() }
        val tombstones = dao.tombstones().map {
            SyncTombstone(
                uuid = it.uuid,
                tableName = it.tableName,
                deletedAt = it.deletedAt,
                originDevice = it.originDevice
            )
        }
        return SyncSnapshot(
            generatedAt = generatedAt,
            deviceId = deviceId,
            trips = trips,
            tombstones = tombstones
        )
    }
}
