package cn.yitang.tripbook.data.backup

import kotlinx.serialization.Serializable

/**
 * ============ 备份文件长什么样 ============
 *
 * 一个 JSON 文件，里面是「所有趟 + 每趟的分段 + 每趟的支出」。
 *
 * 【为什么不是 CSV】
 * CSV 表达不了「一趟含多段、每段又可能挂支出」这种层级，
 * 非要导就得拆成三个文件，用户还得自己对齐——备份是给父亲换手机用的，
 * 越少一步手工越好。
 *
 * 【为什么日期是字符串，不是时间戳】
 * 如果哪天文件坏了、或者要手工看一眼，`"departDate": "2026-12-02"` 比
 * `1796000000000` 可读得多。多花几行解析代码，换一份人能看懂的文件。
 *
 * 【schemaVersion 是给未来的自己留的后路】
 * 以后加字段、改字段，总会有用旧版 App 打开新文件的一天。
 * 版本号比当前支持的高，就直接拒绝并提示升级，而不是猜着解析、把账读乱。
 */
@Serializable
data class BackupFile(
    /** 当前是 1。加字段不用改它，改语义或改结构才改 */
    val schemaVersion: Int = SCHEMA_VERSION,
    /** 导出的 App 版本，只用于排查问题，导入时不做判断 */
    val appVersion: String = "",
    /** 导出时刻，ISO 格式，例如 2026-12-08T01:30:00 */
    val exportedAt: String = "",
    val trips: List<BackupTrip> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

@Serializable
data class BackupTrip(
    val id: Long,
    val departDate: String,
    val returnDate: String? = null,
    /** 导出的一定是已确认的趟，这里仍然写出来，是为了文件自解释 */
    val confirmed: Boolean = true,
    /** 判断「是不是同一条记录」的关键：id 会撞，createdAt 不会 */
    val createdAt: Long,
    val updatedAt: Long,
    val segments: List<BackupSegment> = emptyList(),
    val expenses: List<BackupExpense> = emptyList()
)

@Serializable
data class BackupSegment(
    val id: Long,
    val sortIndex: Int,
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    val weightTon: Double = 0.0,
    /** 金额一律存「分」，和数据库里一致，避免小数在 JSON 里变成 4999.9999 */
    val freightCents: Long = 0L,
    val infoFeeCents: Long = 0L,
    val freightReceived: Boolean = false,
    val distanceKm: Int? = null
)

@Serializable
data class BackupExpense(
    val id: Long,
    /** 挂在哪一段上；目前界面不产生这种数据，但结构上留着 */
    val segmentId: Long? = null,
    /** 枚举的 name（FUEL / TOLL…），不认识时导入会落回「加油」 */
    val category: String,
    val amountCents: Long = 0L,
    val date: String,
    /**
     * 小票照片的路径。
     *
     * 【重要】照片本身不在备份文件里：JSON 塞二进制会大到没法用，
     * 真要做图片备份得打成 zip。现在这个字段导入后大概率指向一个不存在的文件，
     * 所以界面上暂时也不显示它。
     */
    val photoPath: String? = null,
    val createdAt: Long = 0L
)

/** 导出结果，给界面报数用 */
data class ExportResult(
    val trips: Int,
    val segments: Int,
    val expenses: Int
)

/**
 * 导入结果。
 *
 * [skippedTrips] 是「这台机器上已经有了，跳过」的趟数——
 * 同一份文件导两次，第二次就是全部跳过，这就是幂等。
 */
data class ImportResult(
    val addedTrips: Int,
    val skippedTrips: Int,
    val addedSegments: Int,
    val addedExpenses: Int
)