package cn.yitang.tripbook.ui.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

/**
 * 设置页。
 *
 * 【只放会被人按的东西】
 * 外观（夜间 / 大字）、备份（导出 / 导入）、版本。
 * 界面上任何一个按了没反应的地方，用户都会当成 bug，所以没做的功能连入口都不留。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    // 没选过就是跟随系统，开关显示的状态得和实际画出来的一致
    val darkChecked = state.darkMode ?: isSystemInDarkTheme()

    /*
     * 备份为什么走 SAF（系统文件选择器）而不是自己往某个目录里写：
     * 一是 App 不需要申请存储权限，父亲不会被权限弹窗拦一道；
     * 二是文件存哪儿他决定——存到网盘目录、存到微信接收目录都行；
     * 三是换手机时他能自己找到那个文件，而不是去猜 App 私有目录。
     */
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::export) }

    val importLauncher = rememberLauncherForActivityResult(
        // 有些文件管理器给 JSON 报的是 text/plain 或 application/octet-stream，
        // 多列几个 MIME，免得文件在选择器里灰着选不中
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::import) }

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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GroupTitle("外观")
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
            }

            Spacer(modifier = Modifier.padding(top = 4.dp))

            GroupTitle("备份")
            SettingCard {
                ActionRow(
                    title = "导出备份",
                    enabled = !busy,
                    onClick = { exportLauncher.launch(backupFileName()) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                ActionRow(
                    title = "导入备份",
                    enabled = !busy,
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream")
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.padding(top = 4.dp))

            GroupTitle("关于")
            SettingCard {
                InfoRow(title = "版本", value = appVersion(LocalContext.current))
            }
        }
    }

    // 导出 / 导入的结果：成功说清导了几趟，失败说清为什么
    message?.let { text ->
        AlertDialog(
            onDismissRequest = viewModel::clearMessage,
            confirmButton = {
                TextButton(onClick = viewModel::clearMessage) { Text("好") }
            },
            title = { Text("备份") },
            text = { Text(text) }
        )
    }
}

/** 默认文件名带上日期，同一天导两次也不会互相覆盖（系统会自动加 (1)） */
private fun backupFileName(): String = "账单备份-${LocalDate.now()}.json"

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

/** 一行可点的动作（导出 / 导入）。右侧箭头是「点了会发生点别的」的信号 */
@Composable
private fun ActionRow(
    title: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            // 正在读写文件时整行变淡，用户能看出「点了但先等着」
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Spacer(modifier = Modifier.weight(1f))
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