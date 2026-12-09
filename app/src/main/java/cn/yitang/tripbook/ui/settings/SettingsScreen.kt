package cn.yitang.tripbook.ui.settings

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.BuildConfig
import cn.yitang.tripbook.data.settings.CloudSettings
import cn.yitang.tripbook.data.sync.CloudConfig
import cn.yitang.tripbook.ui.yiTangFieldColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 设置页。
 *
 * 【只放会被人按的东西】
 * 外观（夜间 / 大字）、云同步（配置 + 立即同步）、版本。
 * 界面上任何一个按了没反应的地方，用户都会当成 bug，所以没做的功能连入口都不留。
 *
 * 【备份导出 / 导入为什么删了】
 * 2.0 起云端那份就是主副本：两台手机各自拉、各自合，不需要再导出一份 JSON 传来传去。
 * 真正的兜底变成「登录坚果云网页端，历史版本自己挑一份」——那件事用浏览器做更靠谱，
 * 也让 App 里少一条「导错了会覆盖账本」的危险路径。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    // 疑似重复页是压栈进去的子页面（不是底栏 tab），导航回调从外面传进来
    onOpenConflicts: () -> Unit = {},
    onOpenExport: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cloud by viewModel.cloud.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val conflictCount by viewModel.conflictCount.collectAsStateWithLifecycle()
    val userName by viewModel.userName.collectAsStateWithLifecycle()
    // 没选过就是跟随系统，开关显示的状态得和实际画出来的一致
    val darkChecked = state.darkMode ?: isSystemInDarkTheme()

    var editing by remember { mutableStateOf(false) }
    var editingName by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            // 底栏 tab 不需要返回箭头：设置不是从哪进去的子页面，它和账本是平级的。
            // 标题同样居中，和账本页保持一致
            CenterAlignedTopAppBar(
                title = { Text("设置") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        // 底部留白由外层导航栏负责
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                // 大字模式下内容会变高，加个滚动免得最后一组被底栏挡住
                .verticalScroll(rememberScrollState())
                // 滚到底时最后一张卡片别贴着底栏：padding 放在 verticalScroll 之后，
                // 才算在「内容」里，滚动到底也能看见这一截空白
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            /*
             * 「本机」= 只影响这台手机、换了手机就该重新设一遍的东西。
             * 「云同步」= 两台手机共用一份账、和坚果云有关的东西。
             *
             * 用户名放「本机」这一组，即使它现在会跟着快照传到另一台：
             * 它仍然是「这台手机是谁」的一句话，不是账目配置。
             * 用户要改的永远是「我这台叫什么」，不会去想「账本里那条设备记录」。
             */
            GroupTitle("本机")
            SettingCard {
                SwitchRow(
                    title = "夜间模式",
                    checked = darkChecked,
                    onCheckedChange = viewModel::setDarkMode
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SwitchRow(
                    title = "大字模式",
                    checked = state.largeText,
                    onCheckedChange = viewModel::setLargeText
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ValueActionRow(
                    title = "用户名",
                    value = userName.ifBlank { "未命名" },
                    onClick = { editingName = true }
                )
            }

            Spacer(modifier = Modifier.padding(top = 4.dp))

            /*
             * 「数据」放在「云同步」前面：疑似重复和导出都是「账本身的事」，
             * 云同步只是让账在几台手机之间对得上。以前疑似重复挂在云同步里，
             * 找它得先想到「这跟同步有关」——可用户看到的是「有两条一样的账」。
             */
            GroupTitle("数据")
            SettingCard {
                ActionRow(
                    title = "导出 Excel",
                    subtitle = "按时间段导出，一趟汇总 + 分段明细",
                    onClick = onOpenExport
                )
                // 只在真的有料的时候出现。0 处时留一行「没有重复」只是噪音
                if (conflictCount > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    ActionRow(
                        title = "发现 $conflictCount 处疑似重复",
                        subtitle = "两条日期重叠的账，挑一条留下就好",
                        onClick = onOpenConflicts,
                        // 用错误色：这是「需要你动手处理一下」的事，不是普通设置项。
                        // 之前用主色（蓝），混在一堆蓝色可点行里根本跳不出来
                        titleColor = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.padding(top = 4.dp))

            GroupTitle("云同步")
            CloudCard(
                cloud = cloud,
                syncing = syncing,
                autoSync = state.autoSync,
                onAutoSyncChange = viewModel::setAutoSync,
                onEdit = { editing = true },
                onSync = viewModel::syncNow
            )

            Spacer(modifier = Modifier.padding(top = 4.dp))

            GroupTitle("关于")
            SettingCard {
                /*
                 * 环境放在这一组，和版本号挨着：这两条回答的是同一个问题——
                 * 「我手上这个 APK 是什么」。连的是测试目录还是父母那本真账，
                 * 光看账号和目录名未必反应得过来，装错包时这是唯一能立刻发现的线索，
                 * 所以它不该跟着「云盘信息」一起被折进一个条目里。
                 */
                InfoRow(
                    title = "环境",
                    value = if (BuildConfig.ENV == "prod") "生产" else "测试"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                InfoRow(title = "版本", value = appVersion(LocalContext.current))
            }
        }
    }

    if (editing) {
        CloudConfigDialog(
            initial = cloud,
            onDismiss = { editing = false },
            onSave = { config ->
                viewModel.saveCloud(config)
                editing = false
            }
        )
    }

    if (editingName) {
        UserNameDialog(
            initial = userName,
            onDismiss = { editingName = false },
            onSave = { name ->
                viewModel.setUserName(name)
                editingName = false
            }
        )
    }

    message?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::clearMessage,
            confirmButton = {
                TextButton(onClick = viewModel::clearMessage) { Text("好") }
            },
            title = { Text(msg.title) },
            text = { Text(msg.text) }
        )
    }
}

/**
 * 云同步那一块。
 *
 * 没配置和有配置长得完全不同，是故意的：
 * 没配的时候整块只回答「我该去哪儿拿那四个东西」，
 * 配好之后才显示账号、上次同步时间这些「已经不用再管」的信息。
 */
@Composable
private fun CloudCard(
    cloud: CloudSettings,
    syncing: Boolean,
    autoSync: Boolean,
    onAutoSyncChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onSync: () -> Unit
) {
    SettingCard {
        if (!cloud.config.isConfigured) {
            Text(
                text = "两台手机共用一本账，靠坚果云同步。先填一次账号和应用密码。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            )
            Text(
                text = "应用密码在：坚果云网页端 → 账户信息 → 安全选项 → 第三方应用管理 → 添加应用密码。不是登录密码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            ActionRow(title = "填写云盘信息", enabled = !syncing, onClick = onEdit)
            return@SettingCard
        }

        /*
         * 已配置之后的顺序：自动同步 → 立即同步 → 云盘信息。
         *
         * 这个顺序是「按用得着的频率」排的，不是按配置的层级：
         * 自动同步是日常状态（打开就拉、记完就传），扫一眼就知道它在不在；
         * 立即同步是偶尔手点一次；云盘信息是填完就再也不用看的东西。
         *
         * 【为什么云盘信息收成一条】
         * 以前账号、目录各占一行，「上次同步」「修改配置」又各占一行，一屏全被它占满，
         * 而这几行平时没有任何信息量。现在只有一行「账号 · 目录」，点进去才改。
         */
        SwitchRow(
            title = "自动同步",
            checked = autoSync,
            onCheckedChange = onAutoSyncChange
        )
        // 自动同步是背景动作，得说清它什么时候发生，否则「上次同步」的时间会自己变，
        // 父亲会以为是别人在动他的账
        Text(
            text = if (autoSync) {
                "打开 App 时自动拉一次，记完账十几秒后自动上传。"
            } else {
                "关着：只有下拉列表或点「立即同步」才会和云端交换账目。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 12.dp)
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        ActionRow(
            title = if (syncing) "同步中…" else "立即同步",
            // 「上次同步」跟着这一行：它回答的是「我上一次手动/自动拉是什么时候」，
            // 和「现在再拉一次」是同一个问题
            subtitle = "上次同步：" + (cloud.lastSyncAt?.let(::formatSyncTime) ?: "还没同步过"),
            enabled = !syncing,
            onClick = onSync
        )

        cloud.lastError?.let { error ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        ActionRow(
            title = "云盘信息",
            subtitle = "${cloud.config.user} · ${cloud.config.dir}",
            enabled = !syncing,
            onClick = onEdit
        )
    }
}

/**
 * 填云盘信息。
 *
 * 【为什么密码需要「显示」这个按钮】
 * 应用密码是坚果云生成的一串随机字符，手抄到手机上必然出错一次；
 * 看不见字符时，用户只能反复输、反复失败，还以为是密码不对。
 */
@Composable
private fun CloudConfigDialog(
    initial: CloudSettings,
    onDismiss: () -> Unit,
    onSave: (CloudConfig) -> Unit
) {
    var url by remember { mutableStateOf(initial.config.baseUrl) }
    var user by remember { mutableStateOf(initial.config.user) }
    var password by remember { mutableStateOf(initial.config.password) }
    var dir by remember { mutableStateOf(initial.config.dir) }
    var passwordVisible by remember { mutableStateOf(false) }

    val canSave = user.isNotBlank() && password.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        // 手抄 16 位应用密码时误触蒙层关掉，是最让人崩溃的一种「白干」
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("云盘信息") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("WebDAV 地址") },
                    singleLine = true,
                    colors = yiTangFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("账号（坚果云登录邮箱）") },
                    singleLine = true,
                    colors = yiTangFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("应用密码") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        Text(
                            text = if (passwordVisible) "隐藏" else "显示",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { passwordVisible = !passwordVisible }
                                .padding(8.dp)
                        )
                    },
                    colors = yiTangFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dir,
                    onValueChange = { dir = it },
                    label = { Text("云端目录") },
                    singleLine = true,
                    colors = yiTangFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "应用密码在坚果云网页端「安全选项 → 第三方应用管理」里生成，登录密码填了会报 401。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        CloudConfig(
                            baseUrl = url.trim().ifBlank { "https://dav.jianguoyun.com/dav/" },
                            user = user.trim(),
                            password = password.trim(),
                            dir = dir.trim().ifBlank { "账本" }
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 改用户名。
 *
 * 【为什么单独一个弹框，而不是塞进云盘信息里】
 * 名字和坚果云没有关系：它由人填，只是会跟着快照传出去，
 * 目的是让另一台手机认得出「这条是谁记的」。混在「云盘信息」里
 * 只会让人以为它跟账号一样是技术配置。
 *
 * 【为什么空名字不许存】
 * 空名字在冲突卡片上等于没名字，而那张卡片是唯一需要区分「谁记的」的地方。
 * 想不出叫什么的，就用自动生成的「手机-7F3A」，也比空白强。
 */
@Composable
private fun UserNameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("修改用户名") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(12) },
                    label = { Text("用户名") },
                    // 不写「爸 / 妈」：这名字不一定是别人替你记，也可能就是你自己。
                    // 也不限键盘类型——中文名字必须能打，用默认键盘
                    placeholder = { Text("请输入用户名") },
                    singleLine = true,
                    // 未聚焦也要看得出这是个框，见 yiTangFieldColors
                    colors = yiTangFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "这个名字会出现在账上，另一台手机也认得出是谁记的。以后改名，以前的账也跟着显示新名字。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            // 空名不许存：见上面注释。留空就点取消，什么都不变
            TextButton(
                onClick = { onSave(name.trim()) },
                enabled = name.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 「上次同步」只说人话：今天几点、昨天几点，再远就报日期 */
private fun formatSyncTime(at: Long): String {
    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val now = java.time.LocalDate.now()
    return when (time.toLocalDate()) {
        now -> "今天 " + time.format(DateTimeFormatter.ofPattern("HH:mm"))
        now.minusDays(1) -> "昨天 " + time.format(DateTimeFormatter.ofPattern("HH:mm"))
        else -> time.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column { content() }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.weight(1f))
        // 整个 Switch 只有开关本体（和它自带的内边距）可点，右边留 8dp 不铺满
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            // 默认配色下，关着的开关是「浅灰槽 + 更浅的圆点」，在这套浅色主题里几乎看不见边界，
            // 远看像一整块灰。这里把圆点和边框都提到正文灰，关着也能一眼认出是个开关
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.outline,
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

/** 一行可点的动作（立即同步 / 修改配置）。右侧箭头是「点了会发生点别的」的信号 */
@Composable
private fun ActionRow(
    title: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    titleColor: Color? = null,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                // 正在同步时整行变淡，用户能看出「点了但先等着」
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    titleColor != null -> titleColor
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 「左边是名字、右边是当前值」的可点行：值要看得见，但改它得点进去 */
@Composable
private fun ValueActionRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
