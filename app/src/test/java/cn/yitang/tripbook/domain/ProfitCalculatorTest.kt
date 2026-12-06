package cn.yitang.tripbook.domain

import cn.yitang.tripbook.core.Money
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.TripSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 利润口径是唯一值得写单测的地方，逻辑一错整本账都错。
 * 场景直接用你爸那条线：芜湖→长沙(大米) → 长沙→常德(放空) → 常德→马鞍山(棉花) → 马鞍山→芜湖(放空)。
 * 放空的段不用特殊标记，运费留 0 即可。
 */
class ProfitCalculatorTest {

    private fun yuan(value: Long): Long = value * 100

    @Test
    fun `多段来回的毛利计算正确`() {
        val segments = listOf(
            TripSegment(
                sortIndex = 0,
                fromPlace = "芜湖",
                toPlace = "长沙",
                cargoName = "大米",
                freightCents = yuan(5000),
                infoFeeCents = yuan(200)
            ),
            TripSegment(
                sortIndex = 1,
                fromPlace = "长沙",
                toPlace = "常德"
            ),
            TripSegment(
                sortIndex = 2,
                fromPlace = "常德",
                toPlace = "马鞍山",
                cargoName = "棉花",
                freightCents = yuan(3800),
                infoFeeCents = yuan(100)
            ),
            TripSegment(
                sortIndex = 3,
                fromPlace = "马鞍山",
                toPlace = "芜湖"
            )
        )

        val expenses = listOf(
            Expense(category = ExpenseCategory.FUEL, amountCents = yuan(3000)),
            Expense(category = ExpenseCategory.TOLL, amountCents = yuan(1200)),
            Expense(category = ExpenseCategory.LOADING, amountCents = yuan(150))
        )

        val money = ProfitCalculator.compute(segments, expenses)

        // 运费 5000 + 3800
        assertEquals(yuan(8800), money.freight.cents)
        // 信息费 200 + 100
        assertEquals(yuan(300), money.infoFee.cents)
        // 净运费 8500
        assertEquals(yuan(8500), money.netFreight.cents)
        // 支出 4350
        assertEquals(yuan(4350), money.directCost.cents)
        // 毛利 8500 - 4350 = 4150
        assertEquals(yuan(4150), money.grossProfit.cents)

        assertEquals(4, money.segmentCount)
    }

    @Test
    fun `亏钱时毛利是负数`() {
        val segments = listOf(
            TripSegment(freightCents = yuan(1000), infoFeeCents = 0L)
        )
        val expenses = listOf(
            Expense(category = ExpenseCategory.FUEL, amountCents = yuan(1200))
        )

        val money = ProfitCalculator.compute(segments, expenses)

        assertEquals(-yuan(200), money.grossProfit.cents)
        assertTrue(money.grossProfit.isNegative)
    }

    @Test
    fun `空趟没有任何分段和支出时全为零`() {
        val money = ProfitCalculator.compute(emptyList(), emptyList())

        assertEquals(Money.ZERO, money.freight)
        assertEquals(Money.ZERO, money.directCost)
        assertEquals(Money.ZERO, money.grossProfit)
    }
}