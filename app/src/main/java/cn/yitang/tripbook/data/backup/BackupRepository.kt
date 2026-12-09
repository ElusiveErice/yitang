package cn.yitang.tripbook.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.ExpenseCategory
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** 备份过程中「能跟用户解释清楚」的失败。message 会被直接显示在弹窗里 */
class BackupException(message: String) : Exception(message)

/**
 * ============ 备份的导出与导入 ============
 *
 * 【为什么导入是「合并」而不是「整库替换」】
 * 替换要先把本机三张表清空，再从文件重建：文件是十月的，导入后十一月的账就没了。
 * 那是「恢复到某个时刻」的语义，用户点「导入备份」时想的多半是
 * 「把另一台手机上的账合过来」，不是「把现在的账抹掉」。
 * 合并最坏也只是多几条，手动删得掉；替换弄错就是把半年的账清空，救不回来。
 *
 * 【判重的关键：id + createdAt 一起看】
 * 两台手机各自从 1 开始自增，id=5 在自己这边和在父亲那边完全是两条不同的趟。
 * 只按 id 判重，就会把两条不同的账当成同一条，合并完丢一条。
 * 所以只有「同一个 id + 同一个 createdAt」才算同一条记录——
 * createdAt 是创建那一刻的毫秒时间戳，两条独立产生的账撞上的概率基本为零。
 *
 *   本机没有这个 id          → 原 id 插入
 *   有 id 且 createdAt 相同   → 同一条，跳过（这就是重复导入同一份文件时幂等的原因）
 *   有 id 但 createdAt 不同   → id 被别的趟占了，给文件里这条重新分配 id 插入
 *
 * 【分段和支出的 id 为什么不沿用】
 * 只沿用 trip 的 id 就够定位了；段的 id 换掉没有任何副作用（界面 key 用的是段 id，
 * 但列表本来就是按 sortIndex 重排显示的），反而省掉一整套「段 id 也可能撞」的判断。
 * 支出的 segmentId 会跟着做一次老 id → 新 id 的映射。
 */
@Singleton
class BackupRepository @Inject constructor(
    private val database: AppDatabase,
    @ApplicationContext private val context: Context
) {

    private val dao get() = database.tripDao()

    /**
     * ignoreUnknownKeys = true 是给未来留的门：
     * 以后加了字段，用旧版 App 打开新文件也不会直接崩，能读多少读多少。
     */
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun exportTo(uri: Uri): ExportResult = withContext(Dispatchers.IO) {
        val trips = dao.tripsForBackup()
        val file = BackupFile(
            appVersion = appVersionName(),
            exportedAt = LocalDateTime.now().withNano(0).toString(),
            trips = trips.map { it.toBackupTrip() }
        )
        val text = json.encodeToString(BackupFile.serializer(), file)

        // openOutputStream 拿不到就是 provider 那边拒绝了（比如选了个只读目录）
        val stream = context.contentResolver.openOutputStream(uri)
            ?: throw BackupException("打不开这个位置，换一个文件夹再试")
        stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }

        ExportResult(
            trips = trips.size,
            segments = trips.sumOf { it.segments.size },
            expenses = trips.sumOf { it.expenses.size }
        )
    }

    suspend fun importFrom(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: throw BackupException("读不到这个文件")

        val file = try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: Exception) {
            // 解析失败的花样很多（不是 JSON、字段类型不对、空文件），
            // 对用户来说都是同一件事：这文件用不了
            throw BackupException("这个文件不是「账本」的备份，或者内容已经损坏")
        }

        if (file.schemaVersion > BackupFile.SCHEMA_VERSION) {
            throw BackupException("备份来自更新版本的 App，先把 App 升级再导入")
        }

        var addedTrips = 0
        var skippedTrips = 0
        var addedSegments = 0
        var addedExpenses = 0

        database.withTransaction {
            file.trips.forEach { backupTrip ->
                val existing = dao.tripById(backupTrip.id)
                if (existing != null && existing.createdAt == backupTrip.createdAt) {
                    skippedTrips++
                    return@forEach
                }

                val newTripId = dao.insertTrip(
                    backupTrip.toEntity(
                        // id 空着就沿用原 id，保持「同一份文件导回同一台机器后 id 不变」；
                        // 被占用则传 0，让 SQLite 自己分配
                        reuseId = existing == null
                    )
                )
                addedTrips++

                // 段和支出都要改挂到新 tripId（可能是新分配的）上
                val segmentIdMap = mutableMapOf<Long, Long>()
                backupTrip.segments.sortedBy { it.sortIndex }.forEachIndexed { index, s ->
                    val newSegmentId = dao.insertSegment(
                        TripSegment(
                            tripId = newTripId,
                            // 序号重排成 0,1,2…：文件里的 sortIndex 可能有空洞（历史删段留下）
                            sortIndex = index,
                            fromPlace = s.fromPlace,
                            toPlace = s.toPlace,
                            cargoName = s.cargoName,
                            weightTon = s.weightTon,
                            freightCents = s.freightCents,
                            infoFeeCents = s.infoFeeCents,
                            freightReceived = s.freightReceived,
                            distanceKm = s.distanceKm,
                            // v10：备份文件里没有身份字段，导入即视为「这台手机新建的记录」，
                            // 各生成一个新 uuid。备份功能在 2.0 会被 Excel 导出取代，这里不做更细的处理
                            uuid = UUID.randomUUID().toString(),
                            originDevice = IMPORT_DEVICE,
                            updatedAt = backupTrip.updatedAt
                        )
                    )
                    segmentIdMap[s.id] = newSegmentId
                    addedSegments++
                }

                backupTrip.expenses.forEach { e ->
                    dao.insertExpense(
                        Expense(
                            tripId = newTripId,
                            segmentId = e.segmentId?.let { segmentIdMap[it] },
                            // 不认识的枚举名（比如以后删了某一类）落回「加油」，
                            // 而不是让整份备份导入失败
                            category = ExpenseCategory.entries
                                .firstOrNull { it.name == e.category } ?: ExpenseCategory.FUEL,
                            amountCents = e.amountCents,
                            // 日期坏了用今天兜底：一条记录日期不准，
                            // 好过整份文件被拒绝
                            date = runCatching { LocalDate.parse(e.date) }.getOrDefault(LocalDate.now()),
                            photoPath = e.photoPath,
                            createdAt = e.createdAt,
                            uuid = UUID.randomUUID().toString(),
                            originDevice = IMPORT_DEVICE,
                            updatedAt = e.createdAt
                        )
                    )
                    addedExpenses++
                }
            }
        }

        ImportResult(
            addedTrips = addedTrips,
            skippedTrips = skippedTrips,
            addedSegments = addedSegments,
            addedExpenses = addedExpenses
        )
    }

    private fun appVersionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")
}

private fun TripWithDetails.toBackupTrip() = BackupTrip(
    id = trip.id,
    departDate = trip.departDate.toString(),
    returnDate = trip.returnDate?.toString(),
    confirmed = trip.confirmed,
    createdAt = trip.createdAt,
    updatedAt = trip.updatedAt,
    segments = orderedSegments().map { s ->
        BackupSegment(
            id = s.id,
            sortIndex = s.sortIndex,
            fromPlace = s.fromPlace,
            toPlace = s.toPlace,
            cargoName = s.cargoName,
            weightTon = s.weightTon,
            freightCents = s.freightCents,
            infoFeeCents = s.infoFeeCents,
            freightReceived = s.freightReceived,
            distanceKm = s.distanceKm
        )
    },
    // 支出按时间排一下，导出的文件里顺序稳定，方便人眼比对
    expenses = expenses.sortedBy { it.createdAt }.map { e ->
        BackupExpense(
            id = e.id,
            segmentId = e.segmentId,
            category = e.category.name,
            amountCents = e.amountCents,
            date = e.date.toString(),
            photoPath = e.photoPath,
            createdAt = e.createdAt
        )
    }
)

private fun BackupTrip.toEntity(reuseId: Boolean) = Trip(
    id = if (reuseId) id else 0L,
    departDate = runCatching { LocalDate.parse(departDate) }.getOrDefault(LocalDate.now()),
    returnDate = returnDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = null,
    // 备份里只有用户认过的账，导进来就是确认状态
    confirmed = true,
    // v10：导入的趟也是这台手机上的「新记录」，给一个新身份；
    // originDevice 写 import 而不是本机 id，是为了以后排查「这条到底哪来的」
    uuid = UUID.randomUUID().toString(),
    originDevice = IMPORT_DEVICE
)

/** 备份导入产生的记录统一记这个出处，和真实设备 id 区分开 */
private const val IMPORT_DEVICE = "import"