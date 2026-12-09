package cn.yitang.tripbook.ui.conflict

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * ============ 疑似重复 ============
 *
 * 【这个页面解决什么】
 * 父亲和母亲各在自己手机上记了同一次出车，同步之后账本里就有两条。
 * 机器分不清「同一趟记了两次」和「同一天真跑了两趟」，所以把两条摆在一起让人挑。
 *
 * 【三个动作的含义】
 * - 留第 1 / 2 条：另一条软删除，进「最近删除」30 天，点错了还能捞回来
 * - 都留着：这一对记进 ignored_pairs，以后（包括另一台手机）不再问
 *
 * 【为什么把两条的金额都亮出来】
 * 人认「是不是同一趟」靠的不是日期，是「1200 那条是我记的」这种记忆。
 * 只给日期，两条一模一样的日子根本没法选。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictScreen(
    onBack: () -> Unit,
    viewModel: ConflictViewModel = hiltViewModel()
) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("疑似重复") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        if (groups.isEmpty()) {
            EmptyState(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { Explainer() }
                items(groups, key = { it.key }) { group ->
                    ConflictCard(
                        group = group,
                        onKeepFirst = { viewModel.keepFirst(group) },
                        onKeepSecond = { viewModel.keepSecond(group) },
                        onKeepBoth = { viewModel.keepBoth(group) }
                    )
                }
            }
        }
    }
}

@Composable
private fun Explainer() {
    Text(
        text = "下面这些是两台手机在同一段时间里各记的一条。如果其实是同一次出车，" +
            "留下记对的那条就行；如果确实跑了两趟，点「都留着」。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun ConflictCard(
    group: ConflictGroupUi,
    onKeepFirst: () -> Unit,
    onKeepSecond: () -> Unit,
    onKeepBoth: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "看起来是同一次出车",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )

            SideBlock(index = 1, side = group.first)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            SideBlock(index = 2, side = group.second)

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onKeepFirst, modifier = Modifier.weight(1f)) {
                    Text("留第 1 条")
                }
                OutlinedButton(onClick = onKeepSecond, modifier = Modifier.weight(1f)) {
                    Text("留第 2 条")
                }
            }
            // 三个按钮平铺一行会挤成三小块，这个动作又最常用（一天两趟的情况多），
            // 单独占一行，点起来不容易误触
            TextButton(onClick = onKeepBoth, modifier = Modifier.fillMaxWidth()) {
                Text("都留着，以后不再问")
            }
        }
    }
}

@Composable
private fun SideBlock(index: Int, side: ConflictSideUi) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.size(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = side.dateText,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = side.deviceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (side.routeText.isNotBlank()) {
                Text(
                    text = side.routeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "${side.segmentText} · 运费 ¥${side.freightText} · 毛利 ¥${side.profitText}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "最后改动 ${side.updatedText}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "没有需要处理的重复",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = "两台手机记到同一段时间时，这里会出现一张卡片让你挑。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}
