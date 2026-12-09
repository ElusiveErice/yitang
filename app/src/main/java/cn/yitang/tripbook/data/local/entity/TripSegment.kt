package cn.yitang.tripbook.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import cn.yitang.tripbook.core.Money
import java.util.UUID

/**
 * 行程里的一段运输。
 * 例：芜湖→长沙(大米)、长沙→常德(放空)、常德→马鞍山(棉花)、马鞍山→芜湖。
 *
 * 【v5：不再有「空驶」标记】
 * 空驶就是「这段没运费」，运费留空即可，不需要额外勾一个开关。
 * 多一个布尔字段，就多一次点击、多一处可能填反的地方，
 * 而它对算账没有任何影响（空驶的运费本来就是 0）。
 *
 * 【v11：加了重量 weightTon】
 * 记的是这一车拉了多少吨（32.5 这种一位小数），空车/空驶就是 0。
 * 它不参与毛利计算，但对司机有用：能看出这一趟装了多少吨、
 * 以后要算「吨公里」或者回头跟货主核量都靠它。
 * @ColumnInfo(defaultValue = "0") 是给 Room 的迁移校验用的：
 * 数据库里这一列的默认值是 0，实体这边必须声明一致，否则启动时会报 schema 不匹配。
 */
@Entity(
    tableName = "trip_segments",
    foreignKeys = [
        ForeignKey(
            entity = Trip::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("tripId"),
        Index(value = ["uuid"], unique = true)
    ]
)
data class TripSegment(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val tripId: Long = 0L,
    /** 段内排序，用户可拖动，不能依赖自增 id */
    val sortIndex: Int = 0,
    val fromPlace: String = "",
    val toPlace: String = "",
    val cargoName: String = "",
    /** 这一车拉了多少吨，0 = 没填。见 core/Weight.kt */
    @ColumnInfo(defaultValue = "0")
    val weightTon: Double = 0.0,
    /** 运费（分）。没拉到货、放空回来，这里就是 0 */
    val freightCents: Long = 0L,
    /** 信息费/介绍费（分），从运费里扣 */
    val infoFeeCents: Long = 0L,
    /**
     * 这一段的运费收到没有（v12）。
     *
     * 只记「收没收到」，不记金额、不记到账日期：
     * 司机要的是「这趟还有哪段没结」，一句话就能答完；
     * 记了金额就得填表单，一次收货多点三下，反而没人愿意点。
     * 点一下标签就切换，点错了再点一下回来。
     *
     * 运费为 0 的段（放空）没有「收不收」的问题，界面不给它显示标签。
     */
    @ColumnInfo(defaultValue = "0")
    val freightReceived: Boolean = false,
    val distanceKm: Int? = null,

    /**
     * 【v10：跨设备身份】同 [cn.yitang.tripbook.data.local.entity.Trip.uuid]。
     * 分段是最容易被两台手机同时碰的一张表（一个人补路线、另一个人改运费），
     * 所以它比主单更需要一个稳定的身份。
     */
    @ColumnInfo(defaultValue = "")
    val uuid: String = UUID.randomUUID().toString(),

    /** 哪台手机建的（v10）。只记出生地，不随后续修改而变 */
    @ColumnInfo(defaultValue = "")
    val originDevice: String = "",

    /**
     * 最后改动时间（v10）。
     *
     * 分段原来只有「插入」这一个时间点，没有改动记录——
     * 因为以前没有第二个写入者，改完就是最新的。
     * 有了两台手机，就必须能回答「这两个版本哪个更新」，否则合并只能靠猜。
     */
    @ColumnInfo(defaultValue = "0")
    val updatedAt: Long = System.currentTimeMillis()
)

val TripSegment.freight: Money get() = Money(freightCents)

val TripSegment.infoFee: Money get() = Money(infoFeeCents)

/** 实际到手运费 = 运费 − 信息费 */
val TripSegment.netFreight: Money get() = Money(freightCents - infoFeeCents)