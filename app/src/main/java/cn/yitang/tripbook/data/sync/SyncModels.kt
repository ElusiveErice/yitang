package cn.yitang.tripbook.data.sync

import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.model.TripWithDetails
import kotlinx.serialization.Serializable

/**
 * ============ 云端快照长什么样 ============
 *
 * 一台手机把「自己相信的全部账目 + 最近删过什么」拍成一张快照传上去，
 * 另一台拉下来和自己的比对、按行取新的，合并完再传回去。
 *
 * 【为什么不传「改了什么」（增量 / oplog）】
 * 一年几百趟、几千行，整份快照几百 KB。增量协议要维护操作序列、要保证顺序、
 * 要处理「补偿记录丢失」，那套东西的复杂度全都花在省流量上，
 * 而这里一个月也用不掉 1 GB 额度的一个零头。**能整份传，就别做增量。**
 *
 * 【为什么日期还是字符串】
 * 和备份文件同一个理由：文件坏了、或者要手工看一眼时，`"2026-12-02"` 比
 * `1796000000000` 可读。多花几行解析，换一份人能看懂的文件。
 *
 * 【uuid 是唯一身份，自增 id 完全不出现在这个文件里】
 * id 是「本机第几行」，两台手机各数各的。快照里一旦带上 id，
 * 合并就必须小心别把两台机器的行号混着用——不带最干净。
 * 支出挂在哪一段，也是用**段的 uuid**，不是段的 id。
 */
@Serializable
data class SyncSnapshot(
    /** 快照结构版本。将来改字段语义才升，加字段不用动 */
    val schemaVersion: Int = SCHEMA_VERSION,
    /** 生成这一刻的混合时钟时间戳，等于生成它的设备认为的「现在」 */
    val generatedAt: Long = 0L,
    /** 哪台手机拍的这张快照，只用于排查 */
    val deviceId: String = "",
    val trips: List<SyncTrip> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    /**
     * 已经判过「不是重复」的趟对（v11）。
     *
     * 加字段不升 schemaVersion：老版本读到它会忽略（ignoreUnknownKeys），
     * 新版本读到老文件则是空列表——两种组合都安全，只是老版本会多问一次。
     */
    val ignoredPairs: List<SyncIgnoredPair> = emptyList(),
    /**
     * 各台手机叫什么（v12）。
     *
     * 加字段不升 schemaVersion 的老规矩同样适用：老版本读到它忽略，
     * 新版本读到老文件是空列表——只是冲突界面退化成「另一台手机」。
     */
    val devices: List<SyncDevice> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

/**
 * 快照里的「这台手机叫什么」。
 *
 * 只有三两个字段，却让「这条账是谁记的」从「另一台手机」变成「妈」。
 * 合并规则和别的表一样：同一个 deviceId 取 `updatedAt` 大的那份。
 */
@Serializable
data class SyncDevice(
    val deviceId: String,
    val name: String,
    val updatedAt: Long = 0L
) {
    fun fingerprint(): String = "$name|$updatedAt"
}

/**
 * 快照里的「这一对不是重复」。
 *
 * uuidA 一定是字典序小的那个：合并是两边取并集，
 * 不排好序的话同一对会在两台手机上各存一个方向，永远合不到一起。
 */
@Serializable
data class SyncIgnoredPair(
    val uuidA: String,
    val uuidB: String
)

@Serializable
data class SyncTrip(
    val uuid: String,
    val originDevice: String = "",
    /** 出车日期，ISO 的 yyyy-MM-dd */
    val departDate: String,
    val returnDate: String? = null,
    val createdAt: Long,
    /** 合并时判「谁更新」的唯一依据 */
    val updatedAt: Long,
    /** 非空 = 这一趟被删了（进「最近删除」）。主单不用墓碑表，它自己这行就带着删除时间 */
    val deletedAt: Long? = null,
    val confirmed: Boolean = true,
    val segments: List<SyncSegment> = emptyList(),
    val expenses: List<SyncExpense> = emptyList()
) {
    /** 合并打平时的确定性依据，见 [cn.yitang.tripbook.data.sync.MergeEngine] */
    fun fingerprint(): String =
        "$departDate|$returnDate|$createdAt|$updatedAt|$deletedAt|$originDevice"
}

@Serializable
data class SyncSegment(
    val uuid: String,
    val originDevice: String = "",
    val sortIndex: Int = 0,
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    val weightTon: Double = 0.0,
    val freightCents: Long = 0L,
    val infoFeeCents: Long = 0L,
    val freightReceived: Boolean = false,
    val distanceKm: Int? = null,
    val updatedAt: Long = 0L
) {
    fun fingerprint(): String =
        "$sortIndex|$fromPlace|$toPlace|$cargoName|$weightTon|$freightCents|" +
            "$infoFeeCents|$freightReceived|$distanceKm|$updatedAt|$originDevice"
}

@Serializable
data class SyncExpense(
    val uuid: String,
    val originDevice: String = "",
    /** 挂在哪一段上（段的 uuid）；null = 挂整趟。段被删掉之后这里会变成 null，不跟着删 */
    val segmentUuid: String? = null,
    /** 枚举 name（FUEL / TOLL…），不认识的落回「加油」 */
    val category: String,
    val amountCents: Long = 0L,
    /** ISO 的 yyyy-MM-dd */
    val date: String,
    val photoPath: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    fun fingerprint(): String =
        "$segmentUuid|$category|$amountCents|$date|$photoPath|$createdAt|$updatedAt|$originDevice"
}

/**
 * 删除墓碑。表和表里的行都用名字说清楚，不引任何 `@Relation`，
 * 它是一份「曾经存在过什么」的独立记录。
 */
@Serializable
data class SyncTombstone(
    val uuid: String,
    /** 见 [cn.yitang.tripbook.data.local.entity.DeletedRow.TABLE_SEGMENTS] */
    val tableName: String,
    val deletedAt: Long,
    val originDevice: String = ""
) {
    fun fingerprint(): String = "$deletedAt|$originDevice"
}

/**
 * 把库里的一趟摊成快照里的一趟。
 *
 * 支出和段的关联在这里从「本机 id」翻译成「段 uuid」——
 * 这一步必须做，否则另一台手机拿到的 `segmentId = 3` 指的是它自己的第 3 行，
 * 完全是另一段路。
 */
fun TripWithDetails.toSyncTrip(): SyncTrip {
    val ordered = orderedSegments()
    val segmentIdToUuid = ordered.associate { it.id to it.uuid }
    return SyncTrip(
        uuid = trip.uuid,
        originDevice = trip.originDevice,
        departDate = trip.departDate.toString(),
        returnDate = trip.returnDate?.toString(),
        createdAt = trip.createdAt,
        updatedAt = trip.updatedAt,
        deletedAt = trip.deletedAt,
        confirmed = trip.confirmed,
        segments = ordered.map { it.toSyncSegment() },
        // 支出按创建时间排，快照才稳定：同一份数据两次导出必须一模一样，
        // 否则「有没有变化」这件事就没法比（同步要知道什么时候什么都不用传）
        expenses = expenses.sortedBy { it.createdAt }.map { it.toSyncExpense(segmentIdToUuid[it.segmentId]) }
    )
}

fun TripSegment.toSyncSegment(): SyncSegment = SyncSegment(
    uuid = uuid,
    originDevice = originDevice,
    sortIndex = sortIndex,
    fromPlace = fromPlace,
    toPlace = toPlace,
    cargoName = cargoName,
    weightTon = weightTon,
    freightCents = freightCents,
    infoFeeCents = infoFeeCents,
    freightReceived = freightReceived,
    distanceKm = distanceKm,
    updatedAt = updatedAt
)

fun Expense.toSyncExpense(segmentUuid: String?): SyncExpense = SyncExpense(
    uuid = uuid,
    originDevice = originDevice,
    segmentUuid = segmentUuid,
    category = category.name,
    amountCents = amountCents,
    date = date.toString(),
    photoPath = photoPath,
    createdAt = createdAt,
    updatedAt = updatedAt
)
