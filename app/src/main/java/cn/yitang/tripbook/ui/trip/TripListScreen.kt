package cn.yitang.tripbook.ui.trip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripListScreen(
    // 建完新趟直接拿到 id，跳详情页（详情页就是编辑页）；isNew 区分「新建」和「看已有的趟」
    onOpenTrip: (tripId: Long, isNew: Boolean) -> Unit,
    viewModel: TripListViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            // 标题居中（微信那种）：左右两个按钮各占一头，标题在正中间，
            // 视线不用横着扫。顶栏文案和底栏 tab 用同一个词，免得同一个页面两个名字
            CenterAlignedTopAppBar(
                title = { Text("账本") },
                actions = {
                    // 记一趟是整个 App 唯一的入口动作，一直给到右上角，
                    // 比原来右下角的悬浮按钮更顺手：单手拿手机时拇指够得到，
                    // 也不挡列表最后一张卡
                    IconButton(onClick = {
                        viewModel.createTrip(onCreated = { id -> onOpenTrip(id, true) })
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "记一趟",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        // 底下那条导航栏由外层负责留白，这里再补一次就会在列表底部多空一截
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

            state.items.isEmpty() -> EmptyTrips(
                modifier = Modifier.fillMaxSize().padding(padding)
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items = state.items, key = { it.id }) { item ->
                    TripCard(
                        item = item,
                        onClick = { onOpenTrip(item.id, false) },
                        onToggleReceived = viewModel::setFreightReceived
                    )
                }
            }
        }
    }
}

/**
 * 一趟的卡片。
 *
 * ============ 为什么按段铺开，而不是一行路线串 ============
 * 原来是一行「芜湖 → 长沙 → 常德 → 马鞍山」，几趟连起来看全是箭头，看不出哪段拉了多少。
 * 现在每段一行：左边序号，中间路线 + 货物，右边这一段的运费。
 * 好处有两个：
 *   1. 一眼能数出这趟跑了几段、每段挣多少；
 *   2. 运费要不要得回来是按段算的（一车一结），行尾已经留好了位置，
 *      接上 `receivables` 就能在每段后面显示「已收 / 未收」。
 */
@Composable
private fun TripCard(
    item: TripListItem,
    onClick: () -> Unit,
    onToggleReceived: (segmentId: Long, received: Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            // 整趟的收款状态直接铺满整张卡：淡蓝 = 还有钱没到，淡绿 = 收齐了，
            // 没运费的趟保持白色。这样滑列表时不用逐行读，看底色就知道哪几趟要催
            containerColor = tripCardColor(item.hasFreight, item.unreceivedText)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            // 头部：日期 + 状态
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.dateText,
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.weight(1f))
                // 原来是「在途 / 已结束」，可司机当然知道自己回没回家；
                // 换成这趟的钱到没到——这才是打开列表时想知道的事
                ReceivedSummaryTag(
                    unreceivedText = item.unreceivedText,
                    hasFreight = item.hasFreight
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 中间：一段一行
            if (item.segments.isEmpty()) {
                Text(
                    text = "还没填分段",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            } else {
                item.segments.forEachIndexed { index, line ->
                    SegmentLineRow(
                        index = index,
                        line = line,
                        onToggleReceived = { received ->
                            onToggleReceived(line.id, received)
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            // 底部：合计
            val sc = statusColors()
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                MoneyColumn(
                    label = "运费",
                    value = "¥" + item.freightText,
                    modifier = Modifier.weight(1f)
                )
                MoneyColumn(
                    label = "毛利",
                    value = (if (item.profitNegative) "-¥" else "¥") + item.profitText.removePrefix("-"),
                    // 亏钱用红、挣钱用绿；亮暗两套色跟着主题走，暗色下才不会糊成一块
                    valueColor = if (item.profitNegative) sc.unreceivedText else sc.receivedText,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = item.segmentText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 卡片里的一段。
 *
 * 行尾的标签是「这段运费收到没」，点一下就地切换：
 * 收到钱的时候人多半正看着列表，不该为了标一下再进详情页。
 */
@Composable
private fun SegmentLineRow(
    index: Int,
    line: TripSegmentLine,
    onToggleReceived: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 左右留 10dp 让色块和内边距之间还有层次，上下留 2dp 让两段之间不粘连
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(segmentBlockColor(hasFreight = line.received != null, received = line.received == true))
            .padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 序号用中性灰：一段一行的底色已经在表达状态了，序号只是计数，
        // 再用主题蓝就是第三种颜色，红绿之外还多一个抢眼的东西
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${line.from} → ${line.to}",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (line.cargo.isNotBlank()) {
                Text(
                    text = line.cargo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (line.freightText.isNotEmpty()) {
            Text(
                text = "¥" + line.freightText,
                style = MaterialTheme.typography.titleSmall
            )
        }
        line.received?.let { received ->
            Spacer(modifier = Modifier.width(8.dp))
            ReceivedTag(received = received, onClick = { onToggleReceived(!received) })
        }
    }
}

/** 「已收 / 未收」小标签在 ReceivedTag.kt 里，详情页和列表页共用那一份 */

@Composable
private fun MoneyColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor
        )
    }
}

@Composable
private fun EmptyTrips(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.outline
            )
            Text(
                text = "还没有记过一趟",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "点右上角的 +，从出门到回家整趟记一条",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}