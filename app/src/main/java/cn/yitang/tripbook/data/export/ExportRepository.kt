package cn.yitang.tripbook.data.export

import android.content.Context
import android.net.Uri
import cn.yitang.tripbook.data.local.AppDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** 导出失败里「能跟用户解释清楚」的那部分。message 直接显示 */
class ExportException(message: String) : Exception(message)

/**
 * ============ 导出 Excel ============
 *
 * 两张表，回答两个不同的问题：
 * - 「一趟汇总」：这个月跑了多少趟、挣了多少 → 一行一趟
 * - 「分段明细」：每段跑了哪到哪、拉了多少吨、哪笔钱还没收 → 一行一段
 *
 * 【为什么不做第三张「支出明细」】
 * 支出在汇总里已经落成「支出合计」一列，够父亲对账；
 * 再加一张表，他自己翻不起来，Excel 里也没人愿意看三个 sheet。
 * 真要查某笔支出，回 App 点开那一趟更快。
 *
 * 【为什么金额用 ProfitCalculator 而不是各列自己加】
 * 全 App 只有一套利润口径（净运费 = 运费 − 信息费，毛利 = 净运费 − 支出）。
 * 导出如果自己算一遍，迟早和界面对不上，然后就没人信这张表了。
 *
 * 这里只管「取数 + 写文件」，表格长什么样在 [ExcelSheets]。
 */
@Singleton
class ExportRepository @Inject constructor(
    private val database: AppDatabase,
    @ApplicationContext private val context: Context
) {

    data class ExportResult(
        val trips: Int,
        val segments: Int,
        val expenses: Int
    )

    /** 界面上的「共 N 趟」。只查计数，不把段和支出捞出来 */
    suspend fun countTrips(range: ExportRange): Int =
        database.tripDao().countTripsForExport(range.fromEpochDay, range.toEpochDay)

    suspend fun exportTo(uri: Uri, range: ExportRange): ExportResult = withContext(Dispatchers.IO) {
        val trips = database.tripDao().tripsForExport(range.fromEpochDay, range.toEpochDay)
        if (trips.isEmpty()) {
            throw ExportException("这段时间里没有记录，换个区间再试")
        }

        // openOutputStream 拿不到就是 provider 那边拒绝了（选了个只读目录之类）
        val stream = context.contentResolver.openOutputStream(uri)
            ?: throw ExportException("打不开这个位置，换一个文件夹再试")
        try {
            Xlsx.write(stream, ExcelSheets.build(trips))
        } finally {
            runCatching { stream.close() }
        }

        ExportResult(
            trips = trips.size,
            segments = trips.sumOf { it.segments.size },
            expenses = trips.sumOf { it.expenses.size }
        )
    }

    companion object {
        const val SHEET_SUMMARY = ExcelSheets.SHEET_SUMMARY
        const val SHEET_DETAIL = ExcelSheets.SHEET_DETAIL

        /** SAF 里用来筛「只显示 Excel」的 MIME */
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
