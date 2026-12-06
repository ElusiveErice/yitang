# 一趟 · 货车账本
# 默认不混淆；开启混淆时保留 Room 生成的实现类与 Hilt 入口
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }