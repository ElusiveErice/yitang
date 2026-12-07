package cn.yitang.tripbook.domain

import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.entity.amount
import cn.yitang.tripbook.data.local.entity.freight
import cn.yitang.tripbook.data.local.entity.infoFee

/**
 * 一趟的钱账汇总结果。
 * 这是个「算完之后打包」的数据类，只读、没有行为，方便往界面传。
 */
data class TripMoney(
    val freight: Money,        // 运费合计
    val infoFee: Money,        // 信息费合计（找货的中间人抽成）
    val netFreight: Money,     // 净运费 = 运费 - 信息费
    val directCost: Money,     // 本趟直接支出（油、过路、吃饭…）
    val grossProfit: Money,    // 毛利 = 净运费 - 直接支出
    val segmentCount: Int,     // 总段数
    val distanceKm: Int,       // 总里程
    /** 还没收到的运费（只算真的有钱的段，放空段本来就 0） */
    val unreceivedFreight: Money,
    /** 还有几段没收到钱，界面上报「2 段未收」用 */
    val unreceivedCount: Int
)

/**
 * 全 App 唯一的利润口径。
 *
 * 【为什么要单独抽出来，而不是在界面里直接算】
 * 1. 口径一致：列表页、详情页、编辑页底部条的毛利必须完全一样，
 *    如果每处各算一遍，迟早有一处算法跑偏。
 * 2. 可测试：这是纯函数（输入 List，输出对象），不碰数据库、不碰 Android，
 *    所以能写在 test 目录里用 JUnit 直接跑，不用装模拟器。见 ProfitCalculatorTest。
 * 3. 可演进：以后加固定成本分摊、加 ETC 抵扣，只改这里。
 *
 * 【口径定义（要写进 README 的那种）】
 *   净运费 = 运费 − 信息费
 *   毛利   = 净运费 − 本趟直接支出
 *   净利润 = 毛利   − 车辆固定成本分摊（V2 再加，现在故意不算）
 */
object ProfitCalculator {

    /**
     * @param segments 建议传 orderedSegments() 的结果，不过求和与顺序无关，传原 list 也行
     * @param expenses 本趟所有支出
     */
    fun compute(segments: List<TripSegment>, expenses: List<Expense>): TripMoney {
        var freight = Money.ZERO
        var infoFee = Money.ZERO
        var distance = 0
        var unreceived = Money.ZERO
        var unreceivedCount = 0

        // 逐段累加。用 Money 相加而不是 Long 相加，
        // 是为了让「单位是分」这件事在类型上一直被记住。
        for (segment in segments) {
            freight += segment.freight
            infoFee += segment.infoFee
            // 放空的段运费就是 0，直接加进来即可，不需要特判
            distance += segment.distanceKm ?: 0
            // 只有真有运费的段才算「欠款」：放空段没收到也谈不上没收到
            if (segment.freightCents > 0L && !segment.freightReceived) {
                unreceived += segment.freight
                unreceivedCount++
            }
        }

        var cost = Money.ZERO
        for (expense in expenses) {
            cost += expense.amount
        }

        val net = freight - infoFee
        return TripMoney(
            freight = freight,
            infoFee = infoFee,
            netFreight = net,
            directCost = cost,
            grossProfit = net - cost,
            segmentCount = segments.size,
            distanceKm = distance,
            unreceivedFreight = unreceived,
            unreceivedCount = unreceivedCount
        )
    }
}