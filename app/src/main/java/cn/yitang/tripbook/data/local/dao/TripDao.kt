package cn.yitang.tripbook.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import cn.yitang.tripbook.data.local.entity.DeletedRow
import cn.yitang.tripbook.data.local.entity.Expense
import cn.yitang.tripbook.data.local.entity.IgnoredPair
import cn.yitang.tripbook.data.local.entity.Trip
import cn.yitang.tripbook.data.local.entity.TripSegment
import cn.yitang.tripbook.data.local.model.TripWithDetails
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * 行程相关的数据库操作。
 *
 * 【DAO 是什么】
 * 只写接口，不写实现。Room 在编译期（构建流程里的 kspDebugKotlin 任务）
 * 自动生成 AppDatabase_TripDao_Impl，把接口方法翻译成真正的 SQL 执行代码。
 * 好处：SQL 写错是**编译报错**，不是运行时崩溃。
 *
 * 【为什么返回 Flow 而不是 List】
 * Flow 是「可观察查询」：trips 表一变，Room 自动重跑这条 SQL 并推新结果。
 * 界面层不需要任何「手动刷新」逻辑——改完日期、加完分段，页面自动就是最新的。
 *
 * 【v6 起：改成了「按行增删改」】
 * 原来的做法是「保存一趟 = 把分段和支出全删了重插」，简单，但每次保存分段 id 全变，
 * 而且挂在分段上的子表数据会被级联删掉。现在编辑拆成了日期、单段、单笔三个独立动作，
 * 每个动作只碰自己那一行。
 *
 * 【v9 起只剩三张表】
 * receivables / payments 从没有被任何界面写过，已随 MIGRATION_8_9 删掉，
 * 分段下面不再有级联删除的子表。删除分段仍然是物理删除，
 * 但界面给了「撤销」（见 TripRepository.restoreSegment）。
 */
@Dao
interface TripDao {

    /**
     * 列表页的数据源。
     *
     * @Transaction 在这里很关键：查询返回 TripWithDetails（主单 + 分段 + 支出），
     * Room 内部要发好几条 SQL。加上 @Transaction 保证它们跑在同一个事务快照里，
     * 否则可能出现「主单查到了，但那一刻分段正被另一个事务改到一半」的不一致。
     *
     * deletedAt IS NULL 是软删除过滤：删掉的趟次还在表里，只是不显示。
     *
     * confirmed = 1 是「点确定了吗」的过滤（v10）：没点确定的趟只在详情页里活着，
     * 列表永远看不到它。空记录问题在 SQL 层就被挡住，
     * 不再依赖「离开页面时记得删」这种容易跑不完的兜底。
     */
    @Transaction
    @Query(
        "SELECT * FROM trips WHERE deletedAt IS NULL AND confirmed = 1 " +
            "ORDER BY departDate DESC, id DESC"
    )
    fun observeTrips(): Flow<List<TripWithDetails>>

    /** 详情页的数据源。id 不存在时列表为空，Flow 会推 null 出来 */
    @Transaction
    @Query("SELECT * FROM trips WHERE id = :tripId AND deletedAt IS NULL")
    fun observeTrip(tripId: Long): Flow<TripWithDetails?>

    /** 返回新插入行的自增 id */
    @Insert
    suspend fun insertTrip(trip: Trip): Long

    /**
     * 改日期。
     *
     * 这里不用 @Update 整行覆盖，是因为 @Update 要求把 createdAt 之类
     * 不该动的字段一起带回来，漏一个就被清零。只 SET 需要的列最安全。
     */
    @Query(
        "UPDATE trips SET departDate = :departDate, returnDate = :returnDate, updatedAt = :now " +
            "WHERE id = :tripId"
    )
    suspend fun updateDates(
        tripId: Long,
        departDate: LocalDate,
        returnDate: LocalDate?,
        now: Long = System.currentTimeMillis()
    )

    /** 软删除：只打时间戳，不真删。账目数据不做物理删除，误删还能捞回来 */
    @Query("UPDATE trips SET deletedAt = :timestamp, updatedAt = :timestamp WHERE id = :tripId")
    suspend fun softDeleteTrip(tripId: Long, timestamp: Long = System.currentTimeMillis())

    /**
     * 物理删除一条「什么都没填」的空趟次。
     * 只在前面的计数确认过「零分段零支出」时才会被调用，
     * 相当于撤销用户误点「记一趟」的那一下。
     */
    @Query("DELETE FROM trips WHERE id = :tripId")
    suspend fun deleteTripHard(tripId: Long)

    /**
     * 点「确定」：这趟才算真的记下来了，从此出现在列表里。
     *
     * 只 SET 两列，不用 @Update 整行覆盖——整行覆盖要把 createdAt 之类
     * 原样带回来，漏一个就被清零。
     */
    @Query("UPDATE trips SET confirmed = 1, updatedAt = :now WHERE id = :tripId")
    suspend fun confirmTrip(tripId: Long, now: Long = System.currentTimeMillis())

    // ---------- 最近删除（v26） ----------

    /**
     * 「最近删除」列表：被软删除、但还没被清理掉的趟。
     *
     * 带上 confirmed = 1，是因为未确认的草稿根本不算一趟账，
     * 它走了 discardTrip 的物理删除，本来也不会留在这个列表里；
     * 这一条只是防止历史数据里出现「草稿 + 被删」这种不该存在的组合。
     *
     * 按 deletedAt 倒序：刚删的排最前，误删的那一刻要找的一定是它。
     */
    @Transaction
    @Query(
        "SELECT * FROM trips WHERE deletedAt IS NOT NULL AND confirmed = 1 " +
            "ORDER BY deletedAt DESC"
    )
    fun observeDeletedTrips(): Flow<List<TripWithDetails>>

    /**
     * 从「最近删除」里捞回来：把时间戳清空，这趟就重新出现在列表里。
     *
     * 条件里带 `deletedAt IS NOT NULL`：只恢复真的被删过的行，
     * 万一 id 传错、指向一条正常的趟，也不会把它「恢复」成什么奇怪状态。
     *
     * 分段和支出从来没被删过（软删除只碰主单），所以恢复是完整的一趟。
     */
    @Query(
        "UPDATE trips SET deletedAt = NULL, updatedAt = :now " +
            "WHERE id = :tripId AND deletedAt IS NOT NULL"
    )
    suspend fun restoreTrip(tripId: Long, now: Long = System.currentTimeMillis())

    /**
     * 清理：把删除超过保留期的趟真正删掉。
     *
     * 这里必须物理删——留着就是在为「已经不可能再恢复」的数据付存储和备份体积。
     * `trip_segments` / `expenses` 的外键带 ON DELETE CASCADE，
     * 删主单会把它的分段和支出一起带走，不需要手动删子表。
     *
     * 返回删掉的行数，只用于日志，界面不依赖它。
     */
    @Query("DELETE FROM trips WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeDeletedBefore(before: Long): Int

    // ---------- 分段 ----------

    @Insert
    suspend fun insertSegment(segment: TripSegment): Long

    /** 整行更新。调用方必须传回完整的实体（从库里读出来的那份 copy 改几个字段） */
    @Update
    suspend fun updateSegment(segment: TripSegment)

    @Query("DELETE FROM trip_segments WHERE id = :segmentId")
    suspend fun deleteSegment(segmentId: Long)

    /** 新段追加到末尾用：拿到当前最大排序号，+1 就是新段的 sortIndex */
    @Query("SELECT COALESCE(MAX(sortIndex), -1) FROM trip_segments WHERE tripId = :tripId")
    suspend fun maxSortIndex(tripId: Long): Int

    /** 取单行：改一段时先读出来，只覆盖用户能改的字段，其余原样保留 */
    @Query("SELECT * FROM trip_segments WHERE id = :segmentId")
    suspend fun segmentById(segmentId: Long): TripSegment?

    /** 取一趟里所有段的 id，按当前顺序：删段之后用来重新编号 */
    @Query("SELECT id FROM trip_segments WHERE tripId = :tripId ORDER BY sortIndex, id")
    suspend fun segmentIdsInOrder(tripId: Long): List<Long>

    /** 收紧密集排序：删掉中间某段后，后面的 sortIndex 会有空洞，重新排成 0,1,2… */
    @Query("UPDATE trip_segments SET sortIndex = :sortIndex, updatedAt = :now WHERE id = :segmentId")
    suspend fun setSortIndex(segmentId: Long, sortIndex: Int, now: Long)

    /**
     * 只改「运费收到没」这一列。
     *
     * 为什么不走 updateSegment 整行覆盖：那个方法要求调用方先把整行读出来，
     * 而列表页点一下标签时并没有这一行（手上只有展示模型）。
     * 单独一条 UPDATE 只碰一列，也不会有「覆盖了别处刚改的字段」的风险。
     */
    @Query("UPDATE trip_segments SET freightReceived = :received, updatedAt = :now WHERE id = :segmentId")
    suspend fun setFreightReceived(segmentId: Long, received: Boolean, now: Long)

    // ---------- 支出 ----------

    @Insert
    suspend fun insertExpense(expense: Expense): Long

    @Update
    suspend fun updateExpense(expense: Expense)

    /** 取单笔：改一笔时先读出来，只覆盖金额和类型 */
    @Query("SELECT * FROM expenses WHERE id = :expenseId")
    suspend fun expenseById(expenseId: Long): Expense?

    @Query("DELETE FROM expenses WHERE id = :expenseId")
    suspend fun deleteExpense(expenseId: Long)

    // ---------- 计数（判断空趟次用） ----------

    @Query("SELECT COUNT(*) FROM trip_segments WHERE tripId = :tripId")
    suspend fun countSegments(tripId: Long): Int

    @Query("SELECT COUNT(*) FROM expenses WHERE tripId = :tripId")
    suspend fun countExpenses(tripId: Long): Int

    // ---------- 同步（v10） ----------

    /**
     * 全库最新的一次改动时刻，三条查询取最大。
     *
     * HybridClock 用它在进程启动时给自己定基准：手机时间是可以被回拨的
     * （手动改、跨时区、出厂后没对时），只要发出去的时间戳比库里已有的还小，
     * 合并时这条改动就会被当成「旧版本」直接丢掉——而且丢掉的是刚刚记的账。
     */
    @Query(
        "SELECT COALESCE(MAX(m), 0) FROM (" +
            "SELECT MAX(`updatedAt`) AS m FROM `trips` " +
            "UNION ALL SELECT MAX(`updatedAt`) FROM `trip_segments` " +
            "UNION ALL SELECT MAX(`updatedAt`) FROM `expenses`" +
            ")"
    )
    suspend fun maxUpdatedAt(): Long

    /**
     * 记一条墓碑。onConflict REPLACE：同一条被删两次（撤销后又删）时，
     * 后一次的时间戳才是真的，不能因为主键冲突把新时间留下旧的那份。
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTombstone(row: DeletedRow)

    /** 撤销删除：墓碑先撤掉，再把行插回来。两步必须在同一个事务里，否则中途崩溃会留下「行在、墓碑也在」 */
    @Query("DELETE FROM deleted_rows WHERE uuid = :uuid AND tableName = :tableName")
    suspend fun dropTombstone(uuid: String, tableName: String)

    /** 同步时整批取走。数据量是「一年删过多少段/多少笔」，几百条，一次读完最简单 */
    @Query("SELECT * FROM deleted_rows ORDER BY deletedAt")
    suspend fun tombstones(): List<DeletedRow>

    @Query("DELETE FROM deleted_rows WHERE deletedAt < :before")
    suspend fun purgeTombstonesBefore(before: Long): Int

    // ---------- 同步：整库读写（v10） ----------

    /**
     * 拍快照用：**所有**的趟，包括软删除的和未确认的。
     *
     * 和 [tripsForBackup] 的区别正在这里：备份只要「用户认过的账」，
     * 同步必须连删除状态一起带出去——不然另一台不知道这趟被删了，
     * 会把它当成本机缺数据又传回来。
     * 未确认的草稿由上层过滤掉，不在这里查掉，是因为「哪些要传」是同步层的决定。
     */
    @Transaction
    @Query("SELECT * FROM trips ORDER BY departDate, id")
    suspend fun allTripsForSync(): List<TripWithDetails>

    @Query("SELECT * FROM trips WHERE uuid = :uuid")
    suspend fun tripByUuid(uuid: String): Trip?

    @Query("SELECT * FROM trip_segments WHERE uuid = :uuid")
    suspend fun segmentByUuid(uuid: String): TripSegment?

    @Query("SELECT * FROM expenses WHERE uuid = :uuid")
    suspend fun expenseByUuid(uuid: String): Expense?

    /** 整行覆盖写。调用方必须从库里读出来的那份 copy 改字段，id 不能丢 */
    @Update
    suspend fun updateTrip(trip: Trip)

    /** 同步按 uuid 删。物理删——墓碑由同步层单独写，不在这里顺手做 */
    @Query("DELETE FROM trip_segments WHERE uuid = :uuid")
    suspend fun deleteSegmentByUuid(uuid: String)

    @Query("DELETE FROM expenses WHERE uuid = :uuid")
    suspend fun deleteExpenseByUuid(uuid: String)

    @Query("DELETE FROM trips WHERE uuid = :uuid")
    suspend fun deleteTripByUuid(uuid: String)

    @Query("SELECT * FROM deleted_rows WHERE uuid = :uuid AND tableName = :tableName")
    suspend fun tombstone(uuid: String, tableName: String): DeletedRow?

    @Query("DELETE FROM deleted_rows WHERE uuid = :uuid AND tableName = :tableName")
    suspend fun deleteTombstoneByKey(uuid: String, tableName: String)

    // ---------- 疑似重复（v11） ----------

    /**
     * 已经判过「不是重复」的趟对。
     *
     * 界面上要观察它（判完一对，那个卡片就该消失），同步时要把它整批带走。
     * 数据量是「人点过多少次都留着」，几十条封顶，不需要分页。
     */
    @Query("SELECT * FROM ignored_pairs ORDER BY uuidA, uuidB")
    fun observeIgnoredPairs(): Flow<List<IgnoredPair>>

    @Query("SELECT * FROM ignored_pairs ORDER BY uuidA, uuidB")
    suspend fun ignoredPairs(): List<IgnoredPair>

    /** 主键冲突就跳过：同一对判两次（两台手机各点一次）不该报错 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoredPair(pair: IgnoredPair)

    /**
     * 冲突界面「留这条」：把另一条软删除。
     *
     * 为什么按 uuid 而不是 id：冲突界面拿到的是两条 TripWithDetails，
     * 用 uuid 表达「删哪一条」最不容易传错，也不会因为列表刷新拿到过期的 id。
     *
     * 和普通删除走同一套语义（deletedAt + updatedAt），所以对面下次同步
     * 会看到「这条被删了」，而不是「这条丢了又捡回来」。
     */
    @Query("UPDATE trips SET deletedAt = :timestamp, updatedAt = :timestamp WHERE uuid = :uuid")
    suspend fun softDeleteTripByUuid(uuid: String, timestamp: Long)

    // ---------- 导出 Excel（v21） ----------

    /**
     * 按出车日期区间取趟，给导出用。
     *
     * 【为什么按「出车日期」筛，不按回家日期】
     * 司机记的是「哪天出的门」，报表也是按月看出车。
     * 一趟跨月（11/30 出门 12/1 回），按回家日筛会让它出现在十二月，
     * 父亲对不上「十一月底那趟到底算哪个月」。
     *
     * 软删除的不导（那是回收站里的），未确认的草稿也不导（那是没记完的）。
     */
    @Transaction
    @Query(
        """
        SELECT * FROM trips
        WHERE deletedAt IS NULL AND confirmed = 1
          AND departDate >= :fromEpochDay AND departDate <= :toEpochDay
        ORDER BY departDate, id
        """
    )
    suspend fun tripsForExport(fromEpochDay: Long, toEpochDay: Long): List<TripWithDetails>

    /** 界面上的「共 N 趟」用它，不用把几百趟连段和支出一起捞出来 */
    @Query(
        """
        SELECT COUNT(*) FROM trips
        WHERE deletedAt IS NULL AND confirmed = 1
          AND departDate >= :fromEpochDay AND departDate <= :toEpochDay
        """
    )
    suspend fun countTripsForExport(fromEpochDay: Long, toEpochDay: Long): Int

    // ---------- 备份（v20） ----------

    /**
     * 导出用：把「用户看得见的全部」一次读出来。
     *
     * 为什么带上 deletedAt IS NULL 和 confirmed = 1：
     * 备份要的是「账本上的账」，不是整张表的物理镜像。
     * 未确认的草稿是点错留下的落脚点，软删除的趟是误删后还能捞回来的保险，
     * 两者都不是用户认过的账。把它们也写进文件，只会让备份里的趟数对不上列表。
     *
     * 不带 @Transaction 会怎样：主单和它的分段可能读到不同时刻的快照，
     * 导出出一份「主单在、分段少一条」的残缺账。
     */
    @Transaction
    @Query(
        "SELECT * FROM trips WHERE deletedAt IS NULL AND confirmed = 1 " +
            "ORDER BY departDate, id"
    )
    suspend fun tripsForBackup(): List<TripWithDetails>

    /**
     * 导入时判重用：**不**过滤 deletedAt 和 confirmed。
     *
     * 因为 id 可能被一条软删除的趟、或者一条没确认的草稿占着，
     * 只查「看得见的」会误判成「这个 id 空着」，然后插进去撞主键。
     */
    @Query("SELECT * FROM trips WHERE id = :tripId")
    suspend fun tripById(tripId: Long): Trip?
}