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
import androidx.compose.ui.unit.dp
import cn.yitang.tripbook.ui.theme.Blue50
import cn.yitang.tripbook.ui.theme.Blue700
import cn.yitang.tripbook.ui.theme.Green50
import cn.yitang.tripbook.ui.theme.Green700

/**
 * 「已收 / 未收」小标签 —— 详情页和列表页共用一份，免得两边样式慢慢跑偏。
 *
 * 【点一下就是全部交互】
 * 没有弹窗、没有日期、没有金额：司机刚收到钱，点一下变绿就完事。
 * 点错了再点一下回去。
 *
 * 【颜色为什么这么配】
 * - 未收：蓝色系。蓝色在这个 App 里一直表示「还挂着、没结束」（在途标签就是它），
 *   而不是表示错误——没收到钱不是出错，只是还没到。
 * - 已收：绿色系，和毛利那个绿一致，都是「到手了」。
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
            .background(if (received) Green50 else Blue50)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (received) "已收" else "未收",
            style = MaterialTheme.typography.bodySmall,
            color = if (received) Green700 else Blue700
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
            .background(if (allReceived) Green50 else Blue50)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (allReceived) "已收齐" else "未收 ¥$unreceivedText",
            style = MaterialTheme.typography.bodySmall,
            color = if (allReceived) Green700 else Blue700
        )
    }
}