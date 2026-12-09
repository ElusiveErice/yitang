package cn.yitang.tripbook.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库 v1 → v2 迁移。
 *
 * 【这次改了什么】
 * - trips：删掉 startPlace / endPlace / plateNo / driverName
 * - trip_segments：删掉 cargoOwnerId / cargoOwnerName
 * - receivables：删掉 cargoOwnerId / cargoOwnerName
 * - 删除整张 trucks、cargo_owners 表
 * - expenses 结构没变，但旧的 9 类支出要归并成 5 类
 *
 * 【为什么要这么大费周章，不能直接 DROP 掉重建】
 * 直接删库重建 = 用户已经记的账全没了。minSdk 是 26，
 * 而 SQLite 的 `ALTER TABLE ... DROP COLUMN` 要 3.35+（Android 12 才有），
 * 所以只能走「建新表 → 搬数据 → 删旧表 → 改名」这套标准动作。
 *
 * 【为什么先搬到临时表，而不是新表直接对着旧表 INSERT】
 * 因为父子表之间有外键 + ON DELETE CASCADE。
 * 如果先删子表再删父表，那是安全的；
 * 但如果直接 DROP TABLE trips，SQLite 会隐式 DELETE 父表所有行，
 * 级联把 expenses、trip_segments 全删光——账就没了。
 * 所以顺序是：**先把数据抄到没有约束的临时表 → 子表→父表依次删 → 重建 → 从临时表灌回**。
 * 这样任何时刻都不存在「子表指向一个已被删除的父表」的窗口。
 *
 * 【注意】
 * 迁移执行在 Room 给的事务里，SQL 一旦报错整次迁移回滚，
 * App 启动时会直接崩溃（不会静默丢数据）——这是有意的，
 * 宁可让你看见问题，也不要悄悄写坏账本。
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {

        // ---------- 1. 旧数据全部抄到无约束临时表 ----------
        db.execSQL(
            """
            CREATE TABLE `_tmp_trips` AS
            SELECT `id`, `departDate`, `returnDate`, `status`, `remark`,
                   `createdAt`, `updatedAt`, `deletedAt`
            FROM `trips`
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `_tmp_segments` AS
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`, `remark`
            FROM `trip_segments`
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE `_tmp_expenses` AS SELECT * FROM `expenses`")
        db.execSQL(
            """
            CREATE TABLE `_tmp_receivables` AS
            SELECT `id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`
            FROM `receivables`
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE `_tmp_payments` AS SELECT * FROM `payments`")

        // ---------- 2. 子表先删，父表最后删 ----------
        db.execSQL("DROP TABLE `payments`")
        db.execSQL("DROP TABLE `receivables`")
        db.execSQL("DROP TABLE `expenses`")
        db.execSQL("DROP TABLE `trip_segments`")
        db.execSQL("DROP TABLE `trips`")
        // 这两张表整个不要了
        db.execSQL("DROP TABLE IF EXISTS `trucks`")
        db.execSQL("DROP TABLE IF EXISTS `cargo_owners`")

        // ---------- 3. 按 v2 结构重建 ----------
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trips` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `departDate` INTEGER NOT NULL,
              `returnDate` INTEGER,
              `status` TEXT NOT NULL,
              `remark` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              `deletedAt` INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_departDate` ON `trips` (`departDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_status` ON `trips` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_deletedAt` ON `trips` (`deletedAt`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trip_segments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `sortIndex` INTEGER NOT NULL,
              `fromPlace` TEXT NOT NULL,
              `toPlace` TEXT NOT NULL,
              `cargoName` TEXT NOT NULL,
              `emptyRun` INTEGER NOT NULL,
              `freightCents` INTEGER NOT NULL,
              `infoFeeCents` INTEGER NOT NULL,
              `distanceKm` INTEGER,
              `remark` TEXT NOT NULL,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_segments_tripId` ON `trip_segments` (`tripId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `expenses` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `segmentId` INTEGER,
              `category` TEXT NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `date` INTEGER NOT NULL,
              `remark` TEXT NOT NULL,
              `photoPath` TEXT,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_tripId` ON `expenses` (`tripId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_date` ON `expenses` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_category` ON `expenses` (`category`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `receivables` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `segmentId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `dueDate` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`segmentId`) REFERENCES `trip_segments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_segmentId` ON `receivables` (`segmentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_status` ON `receivables` (`status`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `payments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `receivableId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `paidAt` INTEGER NOT NULL,
              `remark` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`receivableId`) REFERENCES `receivables`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_receivableId` ON `payments` (`receivableId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_paidAt` ON `payments` (`paidAt`)")

        // ---------- 4. 数据灌回（父表 → 子表）----------
        // id 也一起带上，这样父子关系不会错位
        db.execSQL(
            """
            INSERT INTO `trips` (`id`, `departDate`, `returnDate`, `status`, `remark`, `createdAt`, `updatedAt`, `deletedAt`)
            SELECT `id`, `departDate`, `returnDate`, `status`, `remark`, `createdAt`, `updatedAt`, `deletedAt`
            FROM `_tmp_trips`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `trip_segments` (`id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                                         `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`, `remark`)
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`, `remark`
            FROM `_tmp_segments`
            """.trimIndent()
        )
        // 旧的 9 类归并到 5 类：停车/摆渡并入过路费，吃饭/其他并入维修（兜底，不丢这笔钱）
        db.execSQL(
            """
            INSERT INTO `expenses` (`id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `remark`, `photoPath`, `createdAt`)
            SELECT `id`, `tripId`, `segmentId`,
                   CASE `category`
                       WHEN 'PARKING' THEN 'TOLL'
                       WHEN 'FERRY'   THEN 'TOLL'
                       WHEN 'MEAL'    THEN 'REPAIR'
                       WHEN 'OTHER'   THEN 'REPAIR'
                       ELSE `category`
                   END,
                   `amountCents`, `date`, `remark`, `photoPath`, `createdAt`
            FROM `_tmp_expenses`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `receivables` (`id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`)
            SELECT `id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`
            FROM `_tmp_receivables`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `payments` (`id`, `receivableId`, `amountCents`, `paidAt`, `remark`, `createdAt`)
            SELECT `id`, `receivableId`, `amountCents`, `paidAt`, `remark`, `createdAt`
            FROM `_tmp_payments`
            """.trimIndent()
        )

        // ---------- 5. 清掉临时表 ----------
        db.execSQL("DROP TABLE `_tmp_payments`")
        db.execSQL("DROP TABLE `_tmp_receivables`")
        db.execSQL("DROP TABLE `_tmp_expenses`")
        db.execSQL("DROP TABLE `_tmp_segments`")
        db.execSQL("DROP TABLE `_tmp_trips`")
    }
}

/**
 * 数据库 v2 → v3 迁移：去掉全部「备注」字段。
 *
 * 影响 trips / trip_segments / expenses / payments 四张表。
 * receivables 本身没有备注，但它是 trip_segments 的子表，
 * 而 DROP TABLE trip_segments 会触发级联，所以它也必须跟着重建一遍。
 *
 * 做法和 1→2 完全一致（SQLite 在 API 26 上不支持 DROP COLUMN）：
 * 抄进无约束临时表 → 子表到父表依次删 → 重建 → 灌回 → 清临时表。
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {

        // ---------- 1. 备份到临时表（不含 remark） ----------
        db.execSQL(
            """
            CREATE TABLE `_tmp2_trips` AS
            SELECT `id`, `departDate`, `returnDate`, `status`, `createdAt`, `updatedAt`, `deletedAt`
            FROM `trips`
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `_tmp2_segments` AS
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`
            FROM `trip_segments`
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `_tmp2_expenses` AS
            SELECT `id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `photoPath`, `createdAt`
            FROM `expenses`
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE `_tmp2_receivables` AS SELECT * FROM `receivables`")
        db.execSQL(
            """
            CREATE TABLE `_tmp2_payments` AS
            SELECT `id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`
            FROM `payments`
            """.trimIndent()
        )

        // ---------- 2. 子表先删，父表最后删 ----------
        db.execSQL("DROP TABLE `payments`")
        db.execSQL("DROP TABLE `receivables`")
        db.execSQL("DROP TABLE `expenses`")
        db.execSQL("DROP TABLE `trip_segments`")
        db.execSQL("DROP TABLE `trips`")

        // ---------- 3. 按 v3 结构重建（备注字段已不存在） ----------
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trips` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `departDate` INTEGER NOT NULL,
              `returnDate` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              `deletedAt` INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_departDate` ON `trips` (`departDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_status` ON `trips` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_deletedAt` ON `trips` (`deletedAt`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trip_segments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `sortIndex` INTEGER NOT NULL,
              `fromPlace` TEXT NOT NULL,
              `toPlace` TEXT NOT NULL,
              `cargoName` TEXT NOT NULL,
              `emptyRun` INTEGER NOT NULL,
              `freightCents` INTEGER NOT NULL,
              `infoFeeCents` INTEGER NOT NULL,
              `distanceKm` INTEGER,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_segments_tripId` ON `trip_segments` (`tripId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `expenses` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `segmentId` INTEGER,
              `category` TEXT NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `date` INTEGER NOT NULL,
              `photoPath` TEXT,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_tripId` ON `expenses` (`tripId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_date` ON `expenses` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_category` ON `expenses` (`category`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `receivables` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `segmentId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `dueDate` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`segmentId`) REFERENCES `trip_segments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_segmentId` ON `receivables` (`segmentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_status` ON `receivables` (`status`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `payments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `receivableId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `paidAt` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`receivableId`) REFERENCES `receivables`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_receivableId` ON `payments` (`receivableId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_paidAt` ON `payments` (`paidAt`)")

        // ---------- 4. 灌回数据（父表 → 子表） ----------
        db.execSQL(
            """
            INSERT INTO `trips` (`id`, `departDate`, `returnDate`, `status`, `createdAt`, `updatedAt`, `deletedAt`)
            SELECT `id`, `departDate`, `returnDate`, `status`, `createdAt`, `updatedAt`, `deletedAt`
            FROM `_tmp2_trips`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `trip_segments` (`id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                                         `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`)
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`
            FROM `_tmp2_segments`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `expenses` (`id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `photoPath`, `createdAt`)
            SELECT `id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `photoPath`, `createdAt`
            FROM `_tmp2_expenses`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `receivables` (`id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`)
            SELECT `id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`
            FROM `_tmp2_receivables`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `payments` (`id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`)
            SELECT `id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`
            FROM `_tmp2_payments`
            """.trimIndent()
        )

        // ---------- 5. 清临时表 ----------
        db.execSQL("DROP TABLE `_tmp2_payments`")
        db.execSQL("DROP TABLE `_tmp2_receivables`")
        db.execSQL("DROP TABLE `_tmp2_expenses`")
        db.execSQL("DROP TABLE `_tmp2_segments`")
        db.execSQL("DROP TABLE `_tmp2_trips`")
    }
}

/**
 * 数据库 v3 → v4 迁移：`trips` 去掉 `status` 列。
 *
 * 原因：状态 = 「回家日期填了没有」，是可以算出来的，
 * 存一列就多了一个会和事实打架的地方。
 *
 * 注意 v4 的 trips 只保留两个索引（departDate、deletedAt），
 * 原来的 index_trips_status 跟着列一起消失。
 *
 * 老数据怎么处理：status 直接丢弃，不参与换算——
 * 因为 returnDate 本来就在，删列之后每行的状态会自动重新算对。
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {

        // ---------- 1. 备份（不含 status） ----------
        db.execSQL(
            """
            CREATE TABLE `_tmp3_trips` AS
            SELECT `id`, `departDate`, `returnDate`, `createdAt`, `updatedAt`, `deletedAt`
            FROM `trips`
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE `_tmp3_segments` AS SELECT * FROM `trip_segments`")
        db.execSQL("CREATE TABLE `_tmp3_expenses` AS SELECT * FROM `expenses`")
        db.execSQL("CREATE TABLE `_tmp3_receivables` AS SELECT * FROM `receivables`")
        db.execSQL("CREATE TABLE `_tmp3_payments` AS SELECT * FROM `payments`")

        // ---------- 2. 子表先删，父表最后删 ----------
        db.execSQL("DROP TABLE `payments`")
        db.execSQL("DROP TABLE `receivables`")
        db.execSQL("DROP TABLE `expenses`")
        db.execSQL("DROP TABLE `trip_segments`")
        db.execSQL("DROP TABLE `trips`")

        // ---------- 3. 重建 ----------
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trips` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `departDate` INTEGER NOT NULL,
              `returnDate` INTEGER,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              `deletedAt` INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_departDate` ON `trips` (`departDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_deletedAt` ON `trips` (`deletedAt`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trip_segments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `sortIndex` INTEGER NOT NULL,
              `fromPlace` TEXT NOT NULL,
              `toPlace` TEXT NOT NULL,
              `cargoName` TEXT NOT NULL,
              `emptyRun` INTEGER NOT NULL,
              `freightCents` INTEGER NOT NULL,
              `infoFeeCents` INTEGER NOT NULL,
              `distanceKm` INTEGER,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_segments_tripId` ON `trip_segments` (`tripId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `expenses` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `segmentId` INTEGER,
              `category` TEXT NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `date` INTEGER NOT NULL,
              `photoPath` TEXT,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_tripId` ON `expenses` (`tripId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_date` ON `expenses` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_category` ON `expenses` (`category`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `receivables` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `segmentId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `dueDate` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`segmentId`) REFERENCES `trip_segments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_segmentId` ON `receivables` (`segmentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_status` ON `receivables` (`status`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `payments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `receivableId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `paidAt` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`receivableId`) REFERENCES `receivables`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_receivableId` ON `payments` (`receivableId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_paidAt` ON `payments` (`paidAt`)")

        // ---------- 4. 灌回（父表 → 子表） ----------
        db.execSQL(
            """
            INSERT INTO `trips` (`id`, `departDate`, `returnDate`, `createdAt`, `updatedAt`, `deletedAt`)
            SELECT `id`, `departDate`, `returnDate`, `createdAt`, `updatedAt`, `deletedAt`
            FROM `_tmp3_trips`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `trip_segments` (`id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                                         `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`)
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `emptyRun`, `freightCents`, `infoFeeCents`, `distanceKm`
            FROM `_tmp3_segments`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `expenses` (`id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `photoPath`, `createdAt`)
            SELECT `id`, `tripId`, `segmentId`, `category`, `amountCents`, `date`, `photoPath`, `createdAt`
            FROM `_tmp3_expenses`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `receivables` (`id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`)
            SELECT `id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`
            FROM `_tmp3_receivables`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `payments` (`id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`)
            SELECT `id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`
            FROM `_tmp3_payments`
            """.trimIndent()
        )

        // ---------- 5. 清临时表 ----------
        db.execSQL("DROP TABLE `_tmp3_payments`")
        db.execSQL("DROP TABLE `_tmp3_receivables`")
        db.execSQL("DROP TABLE `_tmp3_expenses`")
        db.execSQL("DROP TABLE `_tmp3_segments`")
        db.execSQL("DROP TABLE `_tmp3_trips`")
    }
}

/**
 * 数据库 v4 → v5 迁移：`trip_segments` 去掉 `emptyRun` 列。
 *
 * 「空驶」= 这段没运费，运费本来就是 0，不需要单独标记。
 * 老的 emptyRun = 1 的行：它的运费当年被强制写成 0，所以删列之后语义不变，不用换算。
 *
 * 这次只重建 trip_segments 及其子表（receivables → payments），
 * trips 和 expenses 不依赖 trip_segments，原地不动，能少搬两趟数据。
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {

        // ---------- 1. 备份（不含 emptyRun） ----------
        db.execSQL(
            """
            CREATE TABLE `_tmp4_segments` AS
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `freightCents`, `infoFeeCents`, `distanceKm`
            FROM `trip_segments`
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE `_tmp4_receivables` AS SELECT * FROM `receivables`")
        db.execSQL("CREATE TABLE `_tmp4_payments` AS SELECT * FROM `payments`")

        // ---------- 2. 子表先删 ----------
        db.execSQL("DROP TABLE `payments`")
        db.execSQL("DROP TABLE `receivables`")
        db.execSQL("DROP TABLE `trip_segments`")

        // ---------- 3. 重建 ----------
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `trip_segments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `tripId` INTEGER NOT NULL,
              `sortIndex` INTEGER NOT NULL,
              `fromPlace` TEXT NOT NULL,
              `toPlace` TEXT NOT NULL,
              `cargoName` TEXT NOT NULL,
              `freightCents` INTEGER NOT NULL,
              `infoFeeCents` INTEGER NOT NULL,
              `distanceKm` INTEGER,
              FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_segments_tripId` ON `trip_segments` (`tripId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `receivables` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `segmentId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `dueDate` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`segmentId`) REFERENCES `trip_segments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_segmentId` ON `receivables` (`segmentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_receivables_status` ON `receivables` (`status`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `payments` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `receivableId` INTEGER NOT NULL,
              `amountCents` INTEGER NOT NULL,
              `paidAt` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              FOREIGN KEY(`receivableId`) REFERENCES `receivables`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_receivableId` ON `payments` (`receivableId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_paidAt` ON `payments` (`paidAt`)")

        // ---------- 4. 灌回 ----------
        db.execSQL(
            """
            INSERT INTO `trip_segments` (`id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                                         `freightCents`, `infoFeeCents`, `distanceKm`)
            SELECT `id`, `tripId`, `sortIndex`, `fromPlace`, `toPlace`, `cargoName`,
                   `freightCents`, `infoFeeCents`, `distanceKm`
            FROM `_tmp4_segments`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `receivables` (`id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`)
            SELECT `id`, `segmentId`, `amountCents`, `dueDate`, `status`, `createdAt`
            FROM `_tmp4_receivables`
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `payments` (`id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`)
            SELECT `id`, `receivableId`, `amountCents`, `paidAt`, `createdAt`
            FROM `_tmp4_payments`
            """.trimIndent()
        )

        // ---------- 5. 清临时表 ----------
        db.execSQL("DROP TABLE `_tmp4_payments`")
        db.execSQL("DROP TABLE `_tmp4_receivables`")
        db.execSQL("DROP TABLE `_tmp4_segments`")
    }
}

/**
 * 数据库 v5 → v6 迁移：`trips` 加一列 `confirmed`。
 *
 * confirmed = 0 表示「点了记一趟、还没点确定」，这种趟不进列表。
 * 老数据全部按 1 处理——它们都是当年已经记下来的正经账，不能凭空消失。
 *
 * 【这次为什么不用「备份 → 重建 → 灌回」那套】
 * 前四次迁移是因为要**删列**，SQLite 在 Android 8.0（API 26）上没有 DROP COLUMN。
 * 加列不一样，ALTER TABLE ADD COLUMN 从 SQLite 3.2 就有，
 * 一条语句、不动任何已有数据，比搬五张表安全得多。
 * DEFAULT 1 让所有老行自动变成「已确认」，不需要额外的 UPDATE。
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `trips` ADD COLUMN `confirmed` INTEGER NOT NULL DEFAULT 1")
    }
}

/**
 * 数据库 v6 → v7 迁移：`trip_segments` 加一列 `weightTon`（这一车拉了多少吨）。
 *
 * 和 5→6 同一套路：加列不需要搬表，一条 ALTER 就够。
 * 老分段按 0 处理 —— 0 在界面上表示「没填」，不会显示成「0 吨」，
 * 也不会被当成真的拉了 0 吨去参与任何统计。
 *
 * REAL 是 SQLite 的浮点类型，对应 Kotlin 的 Double。
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `trip_segments` ADD COLUMN `weightTon` REAL NOT NULL DEFAULT 0")
    }
}

/**
 * 数据库 v7 → v8 迁移：`trip_segments` 加一列 `freightReceived`（这段运费收到没）。
 *
 * 还是「加列一条 ALTER」，不搬表。
 * 老数据按 0（未收）处理：以前根本没记过这件事，
 * 说「已收」是替用户编事实，说「未收」至少不会漏账——
 * 真收到了，点一下标签就好。
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `trip_segments` ADD COLUMN `freightReceived` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * 数据库 v8 → v9 迁移：删掉 `receivables`（应收）和 `payments`（回款）两张表。
 *
 * 【为什么删】
 * 这两张表从建库那天起就没被任何界面写过——收款这件事最后由
 * `trip_segments.freightReceived` 那个「已收 / 未收」标签接管了（v12），
 * 一个开关就够司机用，没人会去填「应收多少、什么时候到期」。
 * 留着两张永远为空的表，只会在每次改结构时多两份要跟着重建、跟着校验的东西。
 *
 * 【为什么直接 DROP，不用「备份 → 重建 → 灌回」】
 * 前几次那套繁琐动作是为了**删列**（SQLite 3.35 以下没有 DROP COLUMN）。
 * 整表不要了就是一条 DROP TABLE，没有列要搬，也没有数据要留。
 *
 * 【删的顺序】
 * payments 是 receivables 的子表，先删子表再删父表。
 * 反过来也不会出错（DROP 父表不会级联删除子表的数据），
 * 但按「先子后父」写，读代码的人不用停下来想一遍。
 *
 * 【里面的数据会丢吗】
 * 不会丢任何真正的账——这两张表自始至终没有写入路径，必然是空的。
 * 万一有人手工往里面塞过东西，那也不在 App 的语义范围内。
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `payments`")
        db.execSQL("DROP TABLE IF EXISTS `receivables`")
    }
}

/**
 * 数据库 v9 → v10 迁移：为「两台手机共用一个账本」准备身份、时间戳和墓碑。
 *
 * 【这次只加列，不重建表】
 * 要加的东西全是新增列（uuid / originDevice / updatedAt）加一张新表，
 * 属于 SQLite 的 `ALTER TABLE ADD COLUMN` 能覆盖的范围，一条语句一行数据不用搬。
 * 前几次那套「抄临时表 → 重建 → 灌回」只在**删列**时才必需（API 26 的 SQLite 没有 DROP COLUMN）。
 * 能少搬一次就少一次把账搬丢的机会。
 *
 * 【uuid 怎么给老数据补】
 * SQLite 没有 uuid 函数，但拼一段 v4 格式的十六进制就够了：
 * 4 段随机字节当主体，第 13 位固定写 '4'（版本号），第 17 位取 '89ab' 之一（变体位）。
 * 它不需要密码学强度，只需要「两台手机各自随机生成、撞上的概率可以忽略」。
 *
 * 【为什么 UPDATE 之后再建唯一索引】
 * 唯一索引建在空字符串上是会失败的（已有的行全是 ''）。
 * 所以顺序是：加列 → 填满 → 再建索引。反过来会有一条报错，整次迁移回滚，App 打不开。
 *
 * 【老的 updatedAt 填什么】
 * 主单本来就有 updatedAt，不动。分段从来没有这个字段，就借用它所属那一趟的 updatedAt——
 * 分段都是在详情页里跟着那一趟改的，这个近似值比「现在」更接近事实，
 * 也不会让一条三年前的账看起来像今天才动过（那样它会在合并时无脑压过对面）。
 * 支出用 createdAt 回填：那一笔记完之后从没被改过，创建时刻就是最后动过它的时刻。
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {

        // ---------- 1. trips：uuid + originDevice ----------
        db.execSQL("ALTER TABLE `trips` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `trips` ADD COLUMN `originDevice` TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE `trips` SET `uuid` = $UUID_V4_SQL WHERE `uuid` = ''")
        db.execSQL("UPDATE `trips` SET `originDevice` = 'legacy' WHERE `originDevice` = ''")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trips_uuid` ON `trips` (`uuid`)")

        // ---------- 2. trip_segments：uuid + originDevice + updatedAt ----------
        db.execSQL("ALTER TABLE `trip_segments` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `trip_segments` ADD COLUMN `originDevice` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `trip_segments` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `trip_segments` SET `uuid` = $UUID_V4_SQL WHERE `uuid` = ''")
        db.execSQL("UPDATE `trip_segments` SET `originDevice` = 'legacy' WHERE `originDevice` = ''")
        db.execSQL(
            """
            UPDATE `trip_segments`
            SET `updatedAt` = COALESCE(
                (SELECT `updatedAt` FROM `trips` WHERE `trips`.`id` = `trip_segments`.`tripId`),
                0
            )
            WHERE `updatedAt` = 0
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_segments_uuid` ON `trip_segments` (`uuid`)")

        // ---------- 3. expenses：uuid + originDevice + updatedAt ----------
        db.execSQL("ALTER TABLE `expenses` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `expenses` ADD COLUMN `originDevice` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `expenses` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE `expenses` SET `uuid` = $UUID_V4_SQL WHERE `uuid` = ''")
        db.execSQL("UPDATE `expenses` SET `originDevice` = 'legacy' WHERE `originDevice` = ''")
        db.execSQL("UPDATE `expenses` SET `updatedAt` = `createdAt` WHERE `updatedAt` = 0")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_expenses_uuid` ON `expenses` (`uuid`)")

        // ---------- 4. 墓碑表 ----------
        // 分段的删除原来是物理删除，删了就什么都不剩，另一台手机拉下来会把它「复活」。
        // 这张表只记「哪一条 uuid 在哪一刻被删了」，不加任何外键：
        // 它要能独立存在，主单被彻底清理掉也不影响它回答「这一行曾经存在过」。
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `deleted_rows` (
              `uuid` TEXT NOT NULL,
              `tableName` TEXT NOT NULL,
              `deletedAt` INTEGER NOT NULL,
              `originDevice` TEXT NOT NULL,
              PRIMARY KEY(`uuid`, `tableName`)
            )
            """.trimIndent()
        )
    }
}

/**
 * 数据库 v10 → v11：加一张 ignored_pairs。
 *
 * 【为什么不是给 trips 加一列】
 * 「别再问这一对」是个成对的事实，不是每趟自己的属性：
 * A 和 B 不重复，不代表 A 和 C 不重复。放成列，同一趟就只存得下一个结论。
 *
 * 【为什么主键是 (uuidA, uuidB) 而不是自增 id】
 * 这张表要跟着快照在两台手机之间走，自增 id 在对面是另一行。
 * 两个 uuid 排好序当复合主键，同一对无论谁先写进来都只有一行，
 * 合并时「并集」直接靠主键冲突解决（INSERT OR IGNORE）。
 *
 * 【只加表，不动老数据】
 * 没有回填——升级前不存在任何「已判过的一对」，
 * 空表就是正确状态。
 */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `ignored_pairs` (
              `uuidA` TEXT NOT NULL,
              `uuidB` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              PRIMARY KEY(`uuidA`, `uuidB`)
            )
            """.trimIndent()
        )
    }
}

/**
 * v12：多一张 devices（用户名）。
 *
 * 只有列定义，不搬任何旧数据：旧库里的名字在 DataStore 里（`device_name`），
 * SQL 这边读不到它。迁移完第一次启动时由 `UserProfileRepository.ensureSelf()`
 * 把那个名字补进来——**迁移只管结构，搬数据交给知道 DataStore 的那一层**。
 */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `devices` (
              `deviceId` TEXT NOT NULL,
              `name` TEXT NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`deviceId`)
            )
            """.trimIndent()
        )
    }
}

/**
 * 在 SQL 里拼一个 v4 格式的 uuid。
 *
 * 输出形如 `3f2b19c4-8a1d-4e77-9c02-5b6f0d1a2f9e`。
 * 不引 `uuid()` 之类函数：Android 自带的 SQLite 版本差异很大，
 * 只依赖 `hex(randomblob(n))` 和 `random()` 这两个从 3.x 起就有的东西。
 */
private const val UUID_V4_SQL =
    "lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || " +
        "substr(lower(hex(randomblob(2))), 2) || '-' || " +
        "substr('89ab', abs(random()) % 4 + 1, 1) || substr(lower(hex(randomblob(2))), 2) || '-' || " +
        "lower(hex(randomblob(6)))"