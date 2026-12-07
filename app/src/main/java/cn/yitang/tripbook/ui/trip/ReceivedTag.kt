package cn.yitang.tripbook.ui.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import cn.yitang.tripbook.ui.theme.DarkGreenText
import cn.yitang.tripbook.ui.theme.DarkReceivedCard
import cn.yitang.tripbook.ui.theme.DarkReceivedRow
import cn.yitang.tripbook.ui.theme.DarkRedText
import cn.yitang.tripbook.ui.theme.DarkSurface
import cn.yitang.tripbook.ui.theme.DarkUnreceivedCard
import cn.yitang.tripbook.ui.theme.DarkUnreceivedRow
import cn.yitang.tripbook.ui.theme.Green700
import cn.yitang.tripbook.ui.theme.Red700
import cn.yitang.tripbook.ui.theme.ReceivedCard
import cn.yitang.tripbook.ui.theme.ReceivedRow
import cn.yitang.tripbook.ui.theme.UnreceivedCard
import cn.yitang.tripbook.ui.theme.UnreceivedRow

/**
 * 「已收 / 未收」小标签 —— 详情页和列表页共用一份，免得两边样式慢慢跑偏。
 *
 * 【点一下就是全部交互】
 * 没有弹窗、没有日期、没有金额：司机刚收到钱，点一下变绿就完事。
 * 点错了再点一下回去。
 *
 * 【颜色为什么这么配】
 * - 未收：红色系（v16 从蓝改红）。没收到钱是这个 App 里唯一「还欠着」的事，
 *   要让它在列表里冒出来；蓝色原来那套「还在进行中」的说法，司机看着不够急。
 *   选的是很淡的红底 + 深红字，不是报警红，整屏铺开也不刺眼。
 * - 已收：绿色系，和毛利那个绿一致，都是「到手了」。
 * - 标签底是白：v15 给段落行和卡片上了底色之后再发现，浅色标签铺在同色行上几乎融进去了，
 *   白底反而把两个字托了出来，读起来更像一个可以点的按钮。
 *
 * 高度锁 28dp：标签里只有两个字，纯靠内边距撑起来会太矮，点起来费劲；
 * 而 28dp 又不至于把整行的行高撑大（行里有两行文字，本来就 40dp 上下）。
 */
@Composable
fun ReceivedTag(
    received: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sc = statusColors()
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(sc.tagBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (received) "已收" else "未收",
            style = MaterialTheme.typography.bodySmall,
            color = if (received) sc.receivedText else sc.unreceivedText
        )
    }
}

/**
 * 整趟的收款状态标签（列表卡片右上角）。
 *
 * 和分段上那个标签同一套配色，但说的是整趟的事：
 * - 有钱没收到：「未收 ¥8,000」，红色，扫一眼就知道这趟还欠多少；
 * - 全收回来了：「已收齐」，绿色；
 * - 这趟压根没有运费（比如只记了支出）：什么都不画，比画个「已收齐」诚实。
 *
 * 金额直接写在标签里，而不是卡片底部再单独占一行——
 * 「这趟的钱到没到」是看列表时最先想确认的事，放在最容易扫到的位置。
 */
@Composable
fun ReceivedSummaryTag(
    unreceivedText: String,
    hasFreight: Boolean,
    modifier: Modifier = Modifier
) {
    if (!hasFreight) return
    val sc = statusColors()
    val allReceived = unreceivedText.isEmpty()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(sc.tagBackground)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (allReceived) "已收齐" else "未收 ¥$unreceivedText",
            style = MaterialTheme.typography.bodySmall,
            color = if (allReceived) sc.receivedText else sc.unreceivedText
        )
    }
}

/**
 * 收款状态用到的全部颜色，亮色 / 暗色各一套。
 *
 * 【为什么不能直接写死常量】
 * v15 只考虑了亮色：卡片底是近白的淡粉、段落行是淡红，关灯一开夜间模式，
 * 这些近白色块就成了白斑，而字色跟着主题变成了浅灰——等于看不见。
 * 所以整个状态配色必须成对定义，换主题时一起换。
 */
data class StatusColors(
    val unreceivedCard: Color,
    val unreceivedRow: Color,
    val receivedCard: Color,
    val receivedRow: Color,
    val unreceivedText: Color,
    val receivedText: Color,
    /** 标签底：亮色下是白，暗色下是卡片色——始终是「比所在底色更深/更浅一层」的那个 */
    val tagBackground: Color
)

private val LightStatus = StatusColors(
    unreceivedCard = UnreceivedCard,
    unreceivedRow = UnreceivedRow,
    receivedCard = ReceivedCard,
    receivedRow = ReceivedRow,
    unreceivedText = Red700,
    receivedText = Green700,
    tagBackground = Color.White
)

private val DarkStatus = StatusColors(
    unreceivedCard = DarkUnreceivedCard,
    unreceivedRow = DarkUnreceivedRow,
    receivedCard = DarkReceivedCard,
    receivedRow = DarkReceivedRow,
    unreceivedText = DarkRedText,
    receivedText = DarkGreenText,
    tagBackground = DarkSurface
)

/**
 * 按当前主题挑一套。用 surface 的亮度判断亮 / 暗，而不是读系统设置——
 * 用户可能在设置里手动选了夜间模式，那时系统还是亮的。
 */
@Composable
fun statusColors(): StatusColors {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) DarkStatus else LightStatus
}

/**
 * 一趟的卡片底色（列表页）。
 *
 * 三档：
 *   - 这趟有运费、还有没收的 → 淡红，扫一眼就知道要催钱；
 *   - 这趟的运费全到手了     → 淡绿，可以划过去；
 *   - 这趟压根没运费         → 保持卡片本色，不上色。给「还没填」的东西
 *     涂个「已收齐」的绿，比不涂更容易看错。
 */
@Composable
fun tripCardColor(hasFreight: Boolean, unreceivedText: String): Color {
    val sc = statusColors()
    return when {
        !hasFreight -> MaterialTheme.colorScheme.surface
        unreceivedText.isEmpty() -> sc.receivedCard
        else -> sc.unreceivedCard
    }
}

/**
 * 一段运输的底色（列表页每一行、详情页每张段卡）。
 *
 * 和上面同一套颜色，只是深半档——它面积小，太淡了就看不出来。
 * 没运费的段（只拉了一趟顺路，或者只是记个行程）不上色，免得红色泛滥之后
 * 反而看不出哪段真的欠钱。
 */
@Composable
fun segmentBlockColor(hasFreight: Boolean, received: Boolean): Color {
    val sc = statusColors()
    return when {
        !hasFreight -> MaterialTheme.colorScheme.surface
        received -> sc.receivedRow
        else -> sc.unreceivedRow
    }
}