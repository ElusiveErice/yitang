package cn.yitang.tripbook.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * 金额类型。
 *
 * 【为什么不用 Double】
 * 0.1 + 0.2 在二进制浮点里等于 0.30000000000000004。
 * 货车账目要算整趟几百上千块的加减，这种误差积累下来就会变成「App 算错了」。
 * 所以内部一律存「分」的 Long：12.34 元存成 1234，全是整数运算，绝对不丢精度。
 *
 * 【为什么用 value class 而不是普通 class】
 * @JvmInline 表示这个类在运行时会被「拆掉」——编译后 Money 变量就是一个 long，
 * 不会创建对象、不会额外分配内存，零开销。
 * 但编译器仍然会在类型层面拦住你：不能把 Long 直接当 Money 传，防止「元」和「分」混用。
 *
 * 【怎么用】
 *   val a = Money(1234)              // 12.34 元
 *   val b = Money.ofYuan(100)        // 100 元 = 10000 分
 *   val c = a + b                    // 运算符重载，内部就是 Long 相加
 *   a.symbol()                       // "¥12.34"
 *   Money.parse("12.5")              // 输入框文本 → Money，非法返回 null
 */
@JvmInline
value class Money(val cents: Long) : Comparable<Money> {

    /** 实现 Comparable 后可以直接写 `if (profit > Money.ZERO)`，也能用 sortedBy / maxOf */
    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    /** 运算符重载：`a + b` 等价于 `a.plus(b)` */
    operator fun plus(other: Money): Money = Money(cents + other.cents)

    /** `a - b` */
    operator fun minus(other: Money): Money = Money(cents - other.cents)

    /** `-a`，用于「亏钱」时显示负毛利 */
    operator fun unaryMinus(): Money = Money(-cents)

    /** `a * 3`，后续做固定成本按趟分摊会用到 */
    operator fun times(multiplier: Int): Money = Money(cents * multiplier)

    val isZero: Boolean get() = cents == 0L

    val isNegative: Boolean get() = cents < 0L

    /**
     * 纯数字展示："1,234.56"，整数元不显示小数（"13,000" 而不是 "13,000.00"）。
     * 手写而不是用 BigDecimal.toString()，是为了控制千分位和小数位数。
     *
     * 【为什么整数不补 .00】
     * 运费、油费绝大多数是整数，一律补两位小数会让满屏都是 ".00"，
     * 数字本身反而看不清。只有真有角分时才显示小数。
     */
    fun plain(): String {
        val negative = cents < 0
        // 取绝对值自己算，避免 Long.MIN_VALUE 取反溢出的边界问题（这里数据量不会碰到）
        val abs = if (negative) -cents else cents
        val yuan = abs / 100
        val fen = abs % 100
        return buildString {
            if (negative) append('-')
            append(String.format(Locale.CHINA, "%,d", yuan))   // 整数部分 + 千分位
            when {
                fen == 0L -> Unit                                 // 整元：不显示小数点
                fen % 10 == 0L -> append('.').append(fen / 10)    // 12.5 元
                else -> append('.').append(String.format(Locale.CHINA, "%02d", fen))  // 12.35
            }
        }
    }

    /**
     * 回填输入框用："13000" / "12.5"。
     * 和 plain() 的区别只有一条：去掉千分位逗号，
     * 否则用户点进输入框看到 "13,000" 会以为那个逗号也得自己敲。
     */
    fun editText(): String = plain().replace(",", "")

    /** 带货币符号："¥1,234.56"；负数显示成 "-¥1,234.56" 而不是 "¥-1,234.56" */
    fun symbol(): String = if (isNegative) "-¥" + Money(-cents).plain() else "¥" + plain()

    /** 卡片上的大字展示，目前和 symbol() 一样，留个口子方便以后改成不带小数 */
    fun rough(): String = symbol()

    /** 直接 Text("$money") 时走这里 */
    override fun toString(): String = plain()

    companion object {
        val ZERO: Money = Money(0L)

        /** 整数元 → Money，例如 ofYuan(5000) = 5000 元 */
        fun ofYuan(yuan: Long): Money = Money(yuan * 100)

        fun ofYuan(yuan: Int): Money = Money(yuan.toLong() * 100)

        /**
         * 把输入框里的文本解析成 Money。
         * 用 BigDecimal 而不是 toDouble()，因为 double 解析同样有精度问题。
         * 非法输入（空串、单个小数点）返回 null，由调用方决定怎么处理——
         * 视图模型里统一用 `?: 0L` 兜底。
         */
        fun parse(text: String?): Money? {
            val raw = text?.trim()?.replace(",", "")?.replace("¥", "") ?: return null
            if (raw.isEmpty() || raw == "." || raw == "-") return null
            return try {
                // 先四舍五入到两位小数，再右移两位变成「分」，longValueExact 溢出会抛异常
                val decimal = BigDecimal(raw).setScale(2, RoundingMode.HALF_UP)
                Money(decimal.movePointRight(2).longValueExact())
            } catch (e: ArithmeticException) {
                null
            } catch (e: NumberFormatException) {
                null
            }
        }
    }
}

/**
 * 金额输入框的输入过滤。
 *
 * 为什么放在 ViewModel 而不是 Composable 里？
 * 因为我们要保证 **State 里存的永远是干净字符串**，而不是「UI 显示一套、内部数据另一套」。
 * 用户在输入框里敲 "12.345abc"，这里实时过滤成 "12.34"，State 一变 UI 跟着重建。
 *
 * 规则：只留数字和一个小点；小数点后最多两位；整数部分最多 9 位。
 */
fun sanitizeMoneyInput(raw: String): String {
    val filtered = raw.filter { it.isDigit() || it == '.' }
    val dotIndex = filtered.indexOf('.')
    // 没有小数点：直接返回，限制整数长度
    if (dotIndex < 0) return filtered.take(9)
    val head = filtered.substring(0, dotIndex).ifEmpty { "0" }.take(9)
    val tail = filtered.substring(dotIndex + 1).filter { it.isDigit() }.take(2)
    return "$head.$tail"
}