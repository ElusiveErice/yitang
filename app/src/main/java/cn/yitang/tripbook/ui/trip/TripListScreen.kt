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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.data.repository.TripRepository
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripListScreen(
    // 建完新趟直接拿到 id，跳详情页（详情页就是编辑页）；isNew 区分「新建」和「看已有的趟」
    onOpenTrip: (tripId: Long, isNew: Boolean) -> Unit,
    viewModel: TripListViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val refresh by viewModel.refresh.collectAsStateWithLifecycle()
    val scrollToTripId by viewModel.scrollToTripId.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // 回收站是整页共用的一层：列表底部有入口，全空的时候也有入口，
    // 状态放在这里而不是放在某个分支里，两处入口才能打开同一个弹层
    var showTrash by remember { mutableStateOf(false) }

    // 列表的滚动位置放在这里而不是 LazyColumn 里：刚保存完回来要滚到那一条，
    // 而那时列表可能还在重建，只有把 state 提上来才拿得到
    val listState = rememberLazyListState()

    // 刚从详情页回来：等这一趟真的进了当前筛选结果，再滚过去。
    //
    // 【为什么 key 只有 scrollToTripId，不用 items】
    // 筛选刚被改掉时，数据要晚一帧才到。把 items 当 key 的话，
    // 数据一到就重启这个协程，滚到一半的动画被掐断，停在半路。
    // 改成自己轮询「目标出现了没」，动画就能一次跑完。
    LaunchedEffect(scrollToTripId) {
        val id = scrollToTripId ?: return@LaunchedEffect
        val deadline = System.currentTimeMillis() + 2_000L
        while (state.items.none { it.id == id } && System.currentTimeMillis() < deadline) {
            delay(50)
        }
        val index = state.items.indexOfFirst { it.id == id }
        if (index >= 0) listState.animateScrollToItem(index)
        viewModel.consumeScrollTarget()
    }

    // 下拉的结果只在这里说一次，说完就清掉。
    // 用 snackbar 而不是弹框：下拉是随手动作，弹框一挡，刚拉到的列表反而看不见
    LaunchedEffect(refresh.message) {
        val message = refresh.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeRefreshMessage()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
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

            // 「一条都没记过」和「筛完没结果」是两件事：前者要教怎么开始，后者要提示换个条件
            //
            // 【这一屏也能下拉】
            // 刚装好的那一屏就是它：本地空空、云端有账。自动同步万一赶上弱网没成功，
            // 用户看到「还没有数据」又拉不动，只会以为 App 坏了。
            // 但这一屏的内容本身不滚，Material3 的 PullToRefreshBox 收不到 nested scroll，
            // 所以套一层只放一个 item 的 LazyColumn，让这一整块自己成为一个可滚动的载体。
            state.empty -> PullToRefreshBox(
                isRefreshing = refresh.running,
                onRefresh = viewModel::refreshFromCloud,
                modifier = Modifier.fillMaxSize().padding(padding)
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Column(modifier = Modifier.fillParentMaxSize()) {
                            EmptyTrips(modifier = Modifier.weight(1f))
                            // 全删光了也要留一条回去的路，否则「最近删除」就成了一张空头支票
                            if (state.deleted.isNotEmpty()) {
                                TrashEntry(
                                    count = state.deleted.size,
                                    onClick = { showTrash = true },
                                    modifier = Modifier.padding(bottom = 16.dp)
                                )
                            }
                        }
                    }
                }
            }

            else -> Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                FilterRow(
                    state = state,
                    onToggleUnreceived = viewModel::toggleOnlyUnreceived,
                    onSelectMonth = viewModel::setMonth,
                    onSelectCity = viewModel::setCity
                )
                /*
                 * 下拉刷新只包住列表这一块，筛选行不跟着往下走——
                 * 否则整页都在移动，看着像整页在刷新，其实只是列表在拉数据。
                 *
                 * 【为什么「筛完没结果」那个框也能拉】
                 * 它的内容不滚，Material3 收不到 nested scroll，所以拉不动。
                 * 这是有意的取舍：那种状态下用户更需要的是清掉筛选，而不是再等一次网络。
                 * （「一条都没有」那一屏不一样——它是装完之后的第一屏，必须能拉，见上面。）
                 */
                PullToRefreshBox(
                    isRefreshing = refresh.running,
                    onRefresh = viewModel::refreshFromCloud,
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.items.isEmpty()) {
                        NoMatch(modifier = Modifier.fillMaxSize())
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 0.dp,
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
                            // 入口放列表最末尾：需要它的人是「刚删完发现删错了」，
                            // 那一刻他就在列表里，往下滑就能找到；平时它也不占视线
                            if (state.deleted.isNotEmpty()) {
                                item(key = "trash-entry") {
                                    TrashEntry(
                                        count = state.deleted.size,
                                        onClick = { showTrash = true }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTrash) {
        TrashSheet(
            items = state.deleted,
            onRestore = viewModel::restoreTrip,
            onDismiss = { showTrash = false }
        )
    }
}

/**
 * 一行三个筛选器：月份、收款、城市。
 *
 * 【为什么摊成一行，不再用弹窗】
 * 这三个条件都是「打开、挑一个值、关掉」的动作。为它们专门开一个弹窗，
 * 等于每次筛选都要多点两下；摊在列表上方一行，点开就是列表，选完立刻看到结果。
 *
 * 【为什么选中的格子要变色】
 * 列表突然变短而没有明显原因，是最容易让人以为「数据丢了」的场景。
 */
@Composable
private fun FilterRow(
    state: TripListUiState,
    onToggleUnreceived: () -> Unit,
    onSelectMonth: (String?) -> Unit,
    onSelectCity: (String?) -> Unit
) {
    var showMonth by remember { mutableStateOf(false) }
    var showCity by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            FilterPill(
                text = state.months.firstOrNull { it.key == state.filter.monthKey }?.label ?: "月份",
                active = state.filter.monthKey != null,
                showArrow = true,
                onClick = { showMonth = true }
            )
            DropdownMenu(
                expanded = showMonth,
                onDismissRequest = { showMonth = false },
                modifier = Modifier.widthIn(min = 160.dp),
                // 默认的容器色是 surfaceContainer，在这个主题里偏紫；跟卡片统一成白
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp)
            ) {
                FilterMenuItem(
                    text = "全部月份",
                    selected = state.filter.monthKey == null,
                    onClick = {
                        onSelectMonth(null)
                        showMonth = false
                    }
                )
                // 月份不封上限：用得越久，早年那几个月的账也得能翻到。
                // 跨年之后一屏里会出现两个「12月」，所以按年份加一行小标题，
                // 只有真的跨了年才加——否则只有一年的数据时白多一行
                val multiYear = state.months.map { it.key.take(4) }.distinct().size > 1
                var lastYear = ""
                state.months.forEach { month ->
                    val year = month.key.take(4)
                    if (multiYear && year != lastYear) {
                        MenuGroupLabel(text = "${year}年")
                        lastYear = year
                    }
                    FilterMenuItem(
                        text = month.label,
                        selected = state.filter.monthKey == month.key,
                        onClick = {
                            onSelectMonth(month.key)
                            showMonth = false
                        }
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            // 这个不是下拉，点一下就在「全部 / 只看未收」之间切，所以没有箭头
            FilterPill(
                text = if (state.filter.onlyUnreceived) "只看未收" else "收款",
                active = state.filter.onlyUnreceived,
                showArrow = false,
                onClick = onToggleUnreceived
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            FilterPill(
                text = state.filter.city ?: "城市",
                active = state.filter.city != null,
                showArrow = true,
                onClick = { showCity = true }
            )
            DropdownMenu(
                expanded = showCity,
                onDismissRequest = { showCity = false },
                modifier = Modifier.widthIn(min = 160.dp),
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp)
            ) {
                FilterMenuItem(
                    text = "全部城市",
                    selected = state.filter.city == null,
                    onClick = {
                        onSelectCity(null)
                        showCity = false
                    }
                )
                state.cities.forEach { city ->
                    FilterMenuItem(
                        text = city,
                        selected = state.filter.city == city,
                        onClick = {
                            onSelectCity(city)
                            showCity = false
                        }
                    )
                }
            }
        }
    }
}

/** 筛选行里的一个格子：白底胶囊，选中时整块变成主题色的浅底 */
@Composable
private fun FilterPill(
    text: String,
    active: Boolean,
    showArrow: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (active) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = if (showArrow) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            // 三格平分一屏，"2026年12月" 放不下就省略；年份前两位丢了不影响认月份
            fontSize = 13.sp,
            color = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (showArrow) {
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * 下拉菜单里的小标题（年份）。不可点，只负责把长列表分段。
 * 左右缩进和菜单项的文字起点对齐，不额外拉一条分割线——
 * 菜单里再加线，视觉上会碎成好几块。
 */
@Composable
private fun MenuGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp)
    )
}

@Composable
private fun FilterMenuItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        },
        onClick = onClick
    )
}

@Composable
private fun NoMatch(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = "没有符合条件的趟",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 「最近删除」的入口：一行浅色小字，不抢列表的视线。
 *
 * 为什么要留这么一个入口：
 * 删除这趟的确认框写着「账目记录会保留」，删之前人是放心的；
 * 可删完才发现列表里再也找不到它，那句话就成了空话。
 * 软删除的数据一直在库里，缺的只是这个能看见的口子。
 */
@Composable
private fun TrashEntry(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "最近删除 $count 趟",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.outline
        )
    }
}

/**
 * 回收站弹层。
 *
 * 只给「日期 + 几段 + 还原」三样东西。这里不是账本，
 * 是「刚才删错的那一趟在里面吗」，多放金额和路线反而要人多看一眼才能确认。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashSheet(
    items: List<DeletedTripItem>,
    onRestore: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "最近删除",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                // 只提「列多久」，不提库里真留多久：那是同步的内部细节（见 TOMBSTONE_KEEP_DAYS），
                // 对父亲来说「这里只显示 30 天内删的」已经说清了全部他能感知到的事
                text = "这里只列最近 ${TripRepository.TRASH_KEEP_DAYS} 天删的",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (items.isEmpty()) {
                Text(
                    text = "空的",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            } else {
                // 不用 LazyColumn：这里的条数上限就是「30 天内删过几趟」，几十条顶天，
                // 一个可滚动的 Column 更简单，也不用处理嵌套滚动
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.dateText,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = item.segmentText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { onRestore(item.id) }) {
                                Text("还原")
                            }
                        }
                    }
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
    // fillMaxWidth 不能省：调用方给的是 weight(1f)，那只管高度，宽度会缩到文字那么宽，
    // 于是整块内容贴在左边，看着像排版漏了一行。撑满宽度后 contentAlignment 才有意义。
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = "还没有数据",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}