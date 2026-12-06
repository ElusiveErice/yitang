package cn.yitang.tripbook.core

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 重量（吨）。
 *
 * 【为什么重量可以用 Double，金额却不行】
 * 金额要精确到分，做成 Double 会出现 0.1 + 0.2 = 0.30000000000000004 这种误差，
 * 账本差一分钱都是错的。
 * 重量只是「这一车拉了多少吨」，保留一位小数就够（32.5 吨），
 * 不参与任何累加对账，Double 完全够用，也省得再造一个 value class。
 *
 * 【为什么不存成 Int 的「公斤」】
 * 那样每次显示都要除以 1000，输入回填、迁移、跟人核对都要换算，
 * 反而多一层出错的机会。
 *
 * 【0 表示「没填」】
 * 32 吨和「还没填」在界面上要能分开：0 就不显示，不写成「0 吨」。
 */

/** 输入框最多允许的小数位：32.5 吨这种很常见，再多就是称重单上的零头了 */
private const val MAX_DECIMALS = 3

/**
 * 重量输入框的输入过滤。
 *
 * 和 [sanitizeMoneyInput] 同一套思路：State 里永远存干净字符串，
 * 用户敲进 "32.5t" 实时变成 "32.5"，非法字符根本进不了状态。
 * 只留数字和一个小数点；整数部分最多 4 位（最大 9999 吨，挂车也装不了这么多）。
 */
fun sanitizeWeightInput(raw: String): String {
    val filtered = raw.filter { it.isDigit() || it == '.' }
    val dotIndex = filtered.indexOf('.')
    if (dotIndex < 0) return filtered.take(4)
    val head = filtered.substring(0, dotIndex).ifEmpty { "0" }.take(4)
    val tail = filtered.substring(dotIndex + 1).filter { it.isDigit() }.take(MAX_DECIMALS)
    return "$head.$tail"
}

/**
 * 输入框文本 → 吨数。空串、单个小数点返回 null，由调用方兜底成 0。
 * 用 BigDecimal 解析，避免 "32.50000000001" 这种二进制误差被带进库里。
 */
fun parseWeight(text: String?): Double? {
    val raw = text?.trim()?.replace("吨", "")?.replace("t", "") ?: return null
    if (raw.isEmpty() || raw == ".") return null
    return try {
        BigDecimal(raw).setScale(MAX_DECIMALS, RoundingMode.HALF_UP).toDouble()
    } catch (e: NumberFormatException) {
        null
    }
}

/**
 * 回填输入框 / 界面展示用："32"、"32.5"。
 * 整数不补小数点，跟金额那边的规矩保持一致——满屏 ".0" 只会更难看。
 */
fun weightText(ton: Double): String {
    if (ton <= 0.0) return ""
    val stripped = BigDecimal(ton).setScale(MAX_DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros()
    return stripped.toPlainString()
}

/** 卡片上跟货物排在一起的那一小段："32.5 吨"；没填就空串，界面据此不显示 */
fun weightLabel(ton: Double): String = if (ton <= 0.0) "" else "${weightText(ton)} 吨"