# 一趟 · 货车账本

给长途货车司机用的记账 App。核心模型不是普通账本，而是「跑一趟算一趟」：

> **一趟** = 从出车离家到回家，中间可以有多段装卸、多笔运费、几段放空，整体合成一条行程，内部拆成多条分段。
>
> 例：芜湖 → 长沙（大米）→ 常德（放空）→ 马鞍山（棉花）→ 芜湖（放空），是**一趟**。

---

## 技术栈

| 项 | 选型 |
| --- | --- |
| 语言 / UI | Kotlin 2.0.21 + Jetpack Compose + Material 3 |
| 构建 | AGP 8.7.3 + Gradle 8.13 + Gradle KTS + version catalog |
| SDK | compileSdk / targetSdk 35，minSdk 26 |
| 数据库 | Room 2.6.1（KSP），Flow 驱动，schema 已导出到 `app/schemas` |
| DI | Hilt 2.52（KSP） |
| 导航 | Navigation Compose 2.8.4，type-safe `@Serializable` 路由 |
| 序列化 | kotlinx.serialization 1.7.3 |

## 目录结构

```
app/src/main/java/cn/yitang/tripbook/
├── core/                 Money（Long 存分）、日期格式化
├── data/
│   ├── local/            Room：entity / dao / model / Converters / AppDatabase
│   ├── regions/          RegionStore + 搜索（读 assets/regions.txt）
│   ├── settings/         MemoryStore（DataStore 存常用城市与货物次数）
│   └── repository/       TripRepository（一趟的读写全在事务里）
├── domain/               ProfitCalculator（唯一的利润口径，纯函数）
├── di/                   AppModule
└── ui/
    ├── MainActivity.kt   YiTangNavHost.kt
    ├── theme/
    └── trip/             列表 / 详情 两屏（详情页即编辑页）+ 对应 ViewModel

app/src/main/assets/regions.txt   内置地名，每行「省|市|区县」，3398 行
```

## 已实现（V1）

- **记一趟 → 填 → 点右上角「保存」**，这一趟才算真的记下来、才进列表
- **详情页即编辑页**：
  - 出车 / 回家日期点一下弹日历，选完立刻生效
  - 分段点一下开弹窗改；要删就点行尾的垃圾桶（不藏在弹窗里）
  - 一段 = 出发地 / 目的地 / 货物 / **重量（吨）** / 运费 / 信息费；货物和重量排一行，都是可空字段
  - 支出点一下开弹窗改，5 类 + 金额；删除同样在行尾
  - 每一条改动都即时落库，不存在「填一堆忘了保存」；「保存」只出现在新建的趟上，管的是「这趟算不算数」
- 新建的趟没点保存就返回：弹窗「取消 / 离开」；本来就是空的，直接丢掉这趟（列表里不会再冒出空卡片）
- 打开已有的趟：没有保存按钮、返回也不弹窗，改哪条存哪条，返回就是看完了
- 列表：日期区间、**一段一行**（序号 + 路线 + 货物 + 该段运费 + 已收/未收）、合计运费与毛利、段数
- **运费收到没**：每段运费旁一个「未收 / 已收」标签，点一下就切换，列表页和详情页都能点；列表卡片右上角显示整趟的「未收 ¥6,000.1」或「已收齐」，详情页账目卡里是一行「收款」。只记收没收到，不记金额和到账日期
- **收款状态用底色说话**（v15，v16 改红）：整趟卡片淡红 = 还欠钱、淡绿 = 收齐、白 = 这趟没运费；每段行再深半档，红 / 绿各一。扫一遍列表就知道该找谁要钱
- **录入选城市而不是打字**：出发地 / 目的地点开选择器，省 → 市 → 区县 三级下钻，任意一级都能搜；省份列表里**安徽、湖南、江西排最前**，常用城市（最近 12 个）在最上面；内置 31 省 / 362 市 / 约 3000 区县，搜不到还能直接输入
- **货物可输入 + 下拉**：手打或点箭头从「装得最多的 5 个」里挑（按装车次数排，不是按最近）
- 金额一律整元不带小数（真有一角一分才显示，`5000.1` 就是录进了 1 角，不是显示 bug）
- 软删除整趟（`deletedAt`）；分段和支出是物理删除，但**删完底部给一次「撤销」**，点一下就原样插回原位（连 id、排序号一起），几秒内不点就自然生效
- 毛利口径：`毛利 = 运费 − 信息费 − 本趟支出`

## 关键设计约定

1. **金额一律 `Long` 存「分」**，`Money` 值类做运算与格式化，全项目不出现 `Double` 金额。
2. **资金流向只记「收到没」**：`trip_segments.freightReceived` 一个布尔列，点标签切换。早期为「分批收款」设计的 `receivables` / `payments` 两张表从来没有界面写入过，已在 v9 直接删掉——真要做部分收款时再重新设计，不背这个空壳。
3. **按动作保存，不做「整趟大表单」**：改日期、存一段、存一笔各自是独立事务，只写自己那一行。「一次保存写三张表」的老做法已废弃——它会重排分段 id，还会连带删掉挂在分段上的欠款。
4. **不做 destructive migration**：`AppDatabase.MIGRATIONS` 里已挂八条（1→9），以后每升一版往里加，绝不调 `fallbackToDestructiveMigration()`。
5. **利润只在一个地方算**：`ProfitCalculator`，纯函数，已有单元测试覆盖。
6. **能推导的字段不存库**：日期区间本身就是事实，`trip_segments.sortIndex` 之外没有任何「进度类」列。连「在途 / 已结束」这种推导出来的状态也在 v13 删掉了——推导出来也没人看。
7. **地名放 assets，不放源码**：3398 条地名写进 Kotlin 会撑大 `<clinit>`（JVM 单方法 64KB 上限），放 `assets/regions.txt` 后在 IO 线程解析一次，界面用 `StateFlow` 拿。

## 数据库表

| 表 | 说明 |
| --- | --- |
| `trips` | 行程总单（一趟） |
| `trip_segments` | 分段，`tripId` 外键 + `sortIndex` 排序；`weightTon` 是这一车拉了多少吨（0 = 没填）；`freightReceived` 是这段运费收到没 |
| `expenses` | 支出流水，挂整趟，`segmentId` 预留按段归属 |

## 数据结构演进

| 版本 | 变更 | 迁移 |
| --- | --- | --- |
| v1 | 初始：7 张表，含车辆档案与货主 | — |
| v2 | 去掉 `trucks`、`cargo_owners` 两张表；`trips` 删 `startPlace`/`endPlace`/`plateNo`/`driverName`；`trip_segments` 与 `receivables` 删货主字段；支出 9 类归并为 5 类 | `MIGRATION_1_2`：临时表备份 → 子表到父表依次删除 → 按新结构重建 → 数据灌回 |
| v3 | 去掉全部备注字段：`trips` / `trip_segments` / `expenses` / `payments` 各删 `remark` | `MIGRATION_2_3`：同套路重建五张表 |
| v4 | `trips` 删 `status` 列（连带 `index_trips_status`）：在途/已结束改由 `returnDate` 推导 | `MIGRATION_3_4`：重建五张表，status 直接丢弃 |
| v5 | `trip_segments` 删 `emptyRun`：「空驶」不再是一个字段，放空的段把运费留空即可 | `MIGRATION_4_5`：只重建 `trip_segments` → `receivables` → `payments` 三张，`trips`/`expenses` 不动 |
| v6 | `trips` 加 `confirmed`：新建的趟先以 0 落库，点「保存」才变 1、才进列表 | `MIGRATION_5_6`：一条 `ALTER TABLE ADD COLUMN ... DEFAULT 1`，老数据全算已确认 |
| v7 | `trip_segments` 加 `weightTon`（吨）：这一车拉了多少吨 | `MIGRATION_6_7`：一条 `ALTER TABLE ADD COLUMN weightTon REAL NOT NULL DEFAULT 0` |
| v8 | `trip_segments` 加 `freightReceived`：这段运费收到没 | `MIGRATION_7_8`：一条 `ALTER TABLE ADD COLUMN freightReceived INTEGER NOT NULL DEFAULT 0`，老数据一律算「未收」 |
| v9 | 删掉 `receivables`、`payments` 两张表（从来没有任何界面写入过） | `MIGRATION_8_9`：两条 `DROP TABLE`（先子表后父表），没有数据要搬 |

v2 之后：路线不再存在总单上，改由分段推导；欠款不再按货主汇总，改为按趟查看 + 一个总额。

## 交互演进

| 版本 | 变更 | 原因 |
| --- | --- | --- |
| v6 | 删除独立的「编辑页」，列表 / 详情两屏；详情页可改日期，分段与支出改成弹窗 | 原来「看的时候不能改、改的时候看不到账」，两个页面职责重叠；改一个运费要进编辑页再整体保存，太重 |
| v7 | 弹窗输入体验：输入框加可见边框、金额整数不再补 `.00`、出发地/目的地改成城市选择框（内置约 330 个地级市 + 自定义 + 常用记忆）、货物提供 chip 快选 | 没边框时不知道哪里能点；`13,000.00` 一眼看不出是整数；手输城市和货物每趟都要重复打字，而路线、货种高度重复 |
| v8 | ① 地名补到区县（3398 条），选择器改成省→市→区县下钻 + 全表搜索；② 去掉「点这里选城市」这类多余提示文案；③ 货物改成可输入下拉框，只给最常装的前 5 个；④ 删掉弹窗里的说明文字；⑤ 删除按钮从弹窗搬到行尾；⑥ 列表卡片按段铺开，一段一行 | 跑县城线路要多（到「繁昌」而不是「芜湖」）；提示文案和占位文字只会让弹窗变长；chip 一排最多 6 个还不够准，下拉更省地方；删一段要先点开再找按钮多两步；列表原来一行路线串看不出每段拉了多少、挣多少，而且运费是按段结的，得按段看 |
| v9 | 省份列表顺序改成 安徽 → 湖南 → 江西 → 其余（原来按行政大区，安徽排第 12 位要滚一下才看见） | 这三个省是固定跑的区域，其余省份一年也点不了几次；顺序按使用频率排，比按行政区划排更省事 |
| v10 | 详情页右上角加「保存」（只在新建时出现）：新记的一趟先以 `confirmed = false` 落库，点了保存才进列表；没保存就返回弹「取消 / 离开」。编辑已有的趟没有保存按钮、返回也不弹窗 | 老做法是「离开页面时顺手删空记录」，可那个删除是异步的，页面一退 ViewModel 就被清理、协程跟着取消，经常没删成，列表里就留下空卡片。改成在 SQL 里过滤 `confirmed = 1`，空记录从根上就显示不出来；顺带也挡住了系统返回手势绕过清理那条路 |
| v11 | 分段加 `weightTon`（这一车拉了多少吨，一位小数就够）；弹窗里货物右侧多一个「重量（吨）」输入框，卡片上显示成「棉花 · 32.5 吨」 | 司机记一车拉了多少吨是日常，以前只能写在货名里（「棉花32吨」），既搜不准也统计不了；0 表示没填，界面不显示「0 吨」 |
| v12 | 每段运费旁加「未收 / 已收」标签，点一下切换，列表页也能点；列表卡片底部加一行「未收 ¥8,000」，详情页账目卡加「其中未收」 | 一趟拉三段、三个货主分别结账，「哪段还没到账」只能靠脑子记。做成一键切换而不是填金额和日期：钱到账那一刻人多半正看着列表，为了标一下再进详情页、再填两个框，成本高到不会有人用；而「收没收到」这个信息量已经足够回答「还该找谁要钱」 |
| v13 | 删掉「在途 / 已结束」：列表卡片右上角那个位置换成整趟收款状态「未收 ¥6,000.1」/「已收齐」；卡片底部那行未收金额撤掉；详情页账目卡改成一行「收款」。顺带删掉 `TripStatus` 枚举、`Trip.status` 和对应的 TypeConverter | 「这趟跑完了没」司机自己知道，不需要 App 告诉他；同样一个位置，用来显示「这趟的钱到没到」有用得多。状态一删，`Trip.kt` 里那套计算属性和转换器就成了纯摆设，留着只会让后面读代码的人以为它有用 |
| v14 | 分段 / 支出的删除不再弹「确定要删吗」，改成删完在底部给一条「已删掉第 2 段 · 撤销」，点撤销就把那一行原样插回原来的位置（连 id 和 sortIndex 一起） | 删错一段的代价是重填路线、货物、重量、运费四个框，确认框只能让人多点一下而救不了它。改成一键删 + 几秒后悔期，删对的场景省一次点击，删错的场景真的能救回来 |
| v15 | 收款状态从「只有两个字的小标签」升级成整块底色：整趟卡片淡蓝（还有钱没到）/ 淡绿（收齐了）、没运费的白底；每段行再深半档同色。标签底色改白，让字从彩色底上跳出来 | 标签只有两个字的宽度，隔远了在列表里根本扫不到，而「哪几趟还欠钱」恰恰是打开 App 第一个要看的事。颜色比文字快，滑一遍就知道；分级深浅是为了让「整趟」和「单段」两层信息不糊在一起 |
| v16 | 未收的那套从淡蓝改成淡红（卡片 `#FDF4F3`、段落行 `#FBE6E3`），「未收」字样和详情页收款行也一起转红；段落序号从主题蓝改中性灰 | 蓝在这个 App 里一直表示「还在跑、没结束」，可欠着钱和跑没跑完是两件事——按老配色看，列表里一片蓝反而像全是进行中的趟。红是账本上圈欠账的直觉，淡到不刺眼；序号退成灰，是为了让红绿两种颜色独占「状态」这一层信息，屏幕上别再多第三个抢眼的颜色 |

## 代码怎么读（建议顺序）

按「数据从哪来 → 怎么存 → 怎么显示」读，不要一上来就看 Screen。

| 顺序 | 文件 | 一句话 |
| --- | --- | --- |
| 1 | `core/Money.kt` | 金额为什么是 `Long` 的分，而不是 `Double` |
| 2 | `data/local/entity/*.kt` | 3 张表的字段，`trips` 是主单，`trip_segments` 是分段 |
| 3 | `data/local/model/TripWithDetails.kt` | 一趟 = 主单 + 分段 + 支出，`@Embedded` / `@Relation` |
| 4 | `data/local/dao/TripDao.kt` | SQL 与 `Flow`，增删改各自只碰一行 |
| 5 | `data/repository/TripRepository.kt` | 每个用户动作对应一个方法，删段要在同一事务里重排序号；撤销删除就是「原样插回 + 再排一次」 |
| 6 | `domain/ProfitCalculator.kt` | 全 App 唯一的利润口径，纯函数 |
| 7 | `di/AppModule.kt` | 数据库与 DAO 怎么被造出来、为何必须单例 |
| 8 | `ui/YiTangNavHost.kt` | 只有两个路由，`tripId` 如何自动进 `SavedStateHandle` |
| 9 | `ui/trip/TripListViewModel.kt` | `Flow → map → stateIn` 的极简写法，外加建空趟次 |
| 10 | `ui/trip/TripUiModels.kt` | 实体 → 展示模型，界面只吃格式化好的字符串 |
| 11 | `ui/trip/TripDetailViewModel.kt` | 详情页全部状态：`observeTrip` + 弹窗临时状态 + 地名树的 `combine` |
| 12 | `ui/trip/TripDetailScreen.kt` | 日期行、可点的分段/支出行、两个编辑弹窗、三级地名选择器 |
| 13 | `data/regions/RegionStore.kt` | 地名从 assets 读进来、怎么拼成树、怎么搜、省份怎么排优先级 |
| 14 | `ui/trip/ReceivedTag.kt` | 「已收 / 未收」标签，两屏共用；点一下就是一个用户动作 |
| 15 | `data/local/Migrations.kt` | 八次迁移怎么做；为什么加列一条 `ALTER` 就够、删列却要搬五张表、删表只需两条 `DROP` |

### 一条数据从「弹窗点保存」到「页面刷新」的完整链路

1. 弹窗点「保存」→ `TripDetailViewModel.saveSegmentDialog()`
2. 校验（至少填了一样）→ 组装 `SegmentDraft` → `repository.saveSegment()`
3. `TripRepository.saveSegment()` 在 `withTransaction` 内：新增就插一行，修改就先读出来再 copy 覆盖
4. 事务提交，Room 感知 `trip_segments` 变化，重跑 `observeTrip(tripId)` 的 SQL
5. `combine` 重新算 `TripMoney` → `StateFlow` 推新值 → 详情页重组，毛利数字立刻变

这就是为什么全项目没有一个「刷新」按钮：界面是数据库的投影。

## 构建

本机 JAVA_HOME 指向的是 JDK 8，直接跑 Gradle 会失败，用 JDK 17+ 或 Android Studio 自带的 JBR：

```powershell
$env:JAVA_HOME = "E:\Java\jdk-21.0.2+13"
.\gradlew.bat :app:assembleDebug        # 产物 app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat :app:testDebugUnitTest    # 利润计算单测
```

Android Studio 打开本目录即可（Studio 自带 JBR，不受系统 JAVA_HOME 影响）。

## 下一步（按此顺序做）

- **M3** 应收 / 回款 ✅ 已做最简版：每段一个「已收 / 未收」，点一下切换（v12）。分批收款 / 到账日期明确不做——`receivables` / `payments` 两张空表已在 v9 删掉
- **M4** 车辆档案与保养提醒、里程油耗统计
- **M5** 备份导出（SAF 存 CSV/JSON）+ 小票拍照（系统相机 + FileProvider）

> v2 起不再有车辆档案：只有一辆车，车牌固定，以后真需要就放到「设置」里存一次常量，不再每趟录入。