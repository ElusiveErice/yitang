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
import androidx.compose.ui.unit.dp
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
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = modifier
            .heightIn(min = 28.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (received) "已收" else "未收",
            style = MaterialTheme.typography.bodySmall,
            color = if (received) Green700 else Red700
        )
    }
}

/**
 * 整趟的收款状态标签（列表卡片右上角）。
 *
 * 和分段上那个标签同一套配色，但说的是整趟的事：
 * - 有钱没收到：「未收 ¥8,000」，蓝色，扫一眼就知道这趟还欠多少；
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
    val allReceived = unreceivedText.isEmpty()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (allReceived) "已收齐" else "未收 ¥$unreceivedText",
            style = MaterialTheme.typography.bodySmall,
            color = if (allReceived) Green700 else Red700
        )
    }
}

/**
 * 一趟的卡片底色（列表页）。
 *
 * 三档：
 *   - 这趟有运费、还有没收的 → 淡蓝，扫一眼就知道要催钱；
 *   - 这趟的运费全到手了     → 淡绿，可以划过去；
 *   - 这趟压根没运费         → 保持卡片本色，不上色。给「还没填」的东西
 *     涂个「已收齐」的绿，比不涂更容易看错。
 */
@Composable
fun tripCardColor(hasFreight: Boolean, unreceivedText: String): Color = when {
    !hasFreight -> MaterialTheme.colorScheme.surface
    unreceivedText.isEmpty() -> ReceivedCard
    else -> UnreceivedCard
}

/**
 * 一段运输的底色（列表页每一行、详情页每张段卡）。
 *
 * 和上面同一套颜色，只是深半档——它面积小，太淡了就看不出来。
 * 没运费的段（只拉了一趟顺路，或者只是记个行程）不上色，免得蓝色泛滥之后
 * 反而看不出哪段真的欠钱。
 */
@Composable
fun segmentBlockColor(hasFreight: Boolean, received: Boolean): Color = when {
    !hasFreight -> MaterialTheme.colorScheme.surface
    received -> ReceivedRow
    else -> UnreceivedRow
}