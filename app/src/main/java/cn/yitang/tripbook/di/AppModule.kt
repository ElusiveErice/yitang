package cn.yitang.tripbook.di

import android.content.Context
import androidx.room.Room
import cn.yitang.tripbook.data.local.AppDatabase
import cn.yitang.tripbook.data.local.dao.DeviceProfileDao
import cn.yitang.tripbook.data.local.dao.TripDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 依赖注入的「工厂说明书」。
 *
 * 【解决了什么问题】
 * TripRepository 的构造函数要一个 AppDatabase，TripDetailViewModel 又要一个 TripRepository。
 * 手动 new 的话，每个创建点都得自己保证「数据库只建一次」。
 * Hilt 把这条链自动串起来：只要类上写了 @Inject constructor，需要的地方就能自动造出来。
 *
 * 【什么时候必须写 @Module + @Provides】
 * 当某个类你**改不了它的构造函数**时（比如 Room.databaseBuilder、Context、OkHttpClient），
 * 只能在这里手写「怎么创建它」。
 *
 * 【@Singleton 的含义】
 * 整个 App 生命周期只创建一次。数据库必须单例——
 * 两个 RoomDatabase 实例同时操作同一个 db 文件，锁会打架，严重时数据损坏。
 *
 * 【@InstallIn(SingletonComponent) 的含义】
 * 这些实例挂在应用级别，Activity 重建、页面切换都不会重新创建。
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            AppDatabase.NAME
        )
            // 每升一版数据库，MIGRATIONS 里就会多一个 Migration，
            // Room 会自己找「从当前版本到目标版本」的最短路径依次执行。
            // 这里刻意不写 fallbackToDestructiveMigration()：
            // 一旦写了，用户升级 App 时数据库会被直接删库重建，账目全丢。
            .addMigrations(*AppDatabase.MIGRATIONS)
            .build()

    // 把 database 里的 DAO 取出来暴露给 Hilt，
    // 这样 ViewModel 构造函数里直接写 tripDao: TripDao 就能拿到。
    @Provides
    fun provideTripDao(database: AppDatabase): TripDao = database.tripDao()

    /** v12：用户名表，只有几行，单独一个 DAO */
    @Provides
    fun provideDeviceProfileDao(database: AppDatabase): DeviceProfileDao = database.deviceProfileDao()
}