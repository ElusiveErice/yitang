package cn.yitang.tripbook.ui.export

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.yitang.tripbook.data.export.ExportRange
import cn.yitang.tripbook.data.export.ExportRepository
import cn.yitang.tripbook.data.export.RangePreset
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

/**
 * ============ 导出 Excel ============
 *
 * 三步：选区间 → 看「共几趟」→ 点导出，然后系统弹文件选择器让他挑存哪。
 *
 * 【为什么先给「共 N 趟」】
 * 导出是一次性动作，选错区间（比如只导了本月 3 趟，以为导了全年）
 * 要到打开 Excel 才发现。一个数字就能当场确认选对了没有。
 *
 * 【为什么用系统的文件选择器】
 * Android 10 之后应用不能随便往公共目录写；让用户自己选，
 * 下载、微信收藏、网盘都在那个界面里，顺手就解决「导完怎么发出去」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    onBack: () -> Unit,
    viewModel: ExportViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // CreateDocument：系统给一个「新建文件」的界面，返回值是文件的 uri。
    // 用户取消时是 null，什么都不做
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportRepository.MIME_XLSX)
    ) { uri ->
        if (uri != null) viewModel.export(uri)
    }

    fun pickDate(initial: LocalDate, onPicked: (LocalDate) -> Unit) {
        DatePickerDialog(
            context,
            { _, year, monthIndex, day -> onPicked(LocalDate.of(year, monthIndex + 1, day)) },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        ).show()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("导出 Excel") },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "按出车日期挑一段时间，导出的表格里有两页：「一趟汇总」一行一趟，「分段明细」一行一段。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 快捷区间。横向排不下就换行，不为它做横向滚动——老人不会左右滑
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RangePreset.entries.take(3).forEach { preset ->
                        PresetChip(preset, state.preset) { viewModel.selectPreset(preset) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RangePreset.entries.drop(3).forEach { preset ->
                        PresetChip(preset, state.preset) { viewModel.selectPreset(preset) }
                    }
                }
            }

            if (state.preset == RangePreset.CUSTOM) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    DateRow("开始", state.customFrom) { pickDate(state.customFrom, viewModel::setCustomFrom) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DateRow("结束", state.customTo) { pickDate(state.customTo, viewModel::setCustomTo) }
                }
            }

            CountCard(range = state.range, count = state.count, valid = state.rangeValid)

            Button(
                onClick = { launcher.launch(state.fileName) },
                enabled = state.canExport,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.exporting) "正在导出…" else "导出")
            }

            if (state.count == 0) {
                Text(
                    text = "这段时间没有记录。换个区间试试，或者先在账本里记一趟。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    state.result?.let { result ->
        AlertDialog(
            onDismissRequest = viewModel::consumeResult,
            title = { Text("导出完成") },
            text = {
                Text(
                    "共 ${result.trips} 趟、${result.segments} 段、${result.expenses} 笔支出。\n" +
                        "文件名：${state.fileName}"
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::consumeResult) { Text("好") }
            }
        )
    }

    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::consumeError,
            title = { Text("没能导出") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::consumeError) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun PresetChip(preset: RangePreset, selected: RangePreset, onClick: () -> Unit) {
    FilterChip(
        selected = preset == selected,
        onClick = onClick,
        label = { Text(preset.label) }
    )
}

@Composable
private fun DateRow(title: String, date: LocalDate, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = DATE_FORMAT.format(date),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun CountCard(range: ExportRange, count: Int?, valid: Boolean) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "${DATE_FORMAT.format(range.from)} — ${DATE_FORMAT.format(range.to)}",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = when {
                    !valid -> "开始日期晚于结束日期，改一下"
                    count == null -> "正在统计…"
                    count == 0 -> "这段时间没有记录"
                    else -> "共 $count 趟"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (valid) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                }
            )
            Spacer(modifier = Modifier.size(2.dp))
            Text(
                text = "两页：一趟汇总 / 分段明细",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
