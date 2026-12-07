package cn.yitang.tripbook.ui.theme

import androidx.compose.ui.graphics.Color

val Blue900 = Color(0xFF0D47A1)
val Blue700 = Color(0xFF1565C0)
val Blue500 = Color(0xFF1E88E5)
val Blue50 = Color(0xFFE9F2FC)

val Ink = Color(0xFF1A1A1A)
val InkMuted = Color(0xFF6B6B6B)
val Divider = Color(0xFFE4E7EC)
val PageBackground = Color(0xFFF5F7FA)

val Green700 = Color(0xFF2E7D32)
val Green50 = Color(0xFFE8F5E9)
val Red700 = Color(0xFFC62828)
val Red50 = Color(0xFFFDECEA)

// ---------- 收款状态的「底色」 ----------
// 标签只有两个字，隔远了看不见；这里再铺一层整块颜色，扫列表时不用读字就知道哪几段没收钱。
// 四档从淡到浓：卡片底最淡，段落行略深一点，避免整屏糊成一片。
// 未收用蓝、已收用绿，和 ReceivedTag 的标签配色同一套，不另外发明语义。
val UnreceivedCard = Color(0xFFF1F6FD)   // 整趟还有钱没到：卡片底
val UnreceivedRow = Color(0xFFE2EDFB)    // 单段没收到：段落行底
val ReceivedCard = Color(0xFFF4FAF5)     // 整趟收齐了：卡片底
val ReceivedRow = Color(0xFFE9F5EB)      // 单段收到了：段落行底

val DarkBackground = Color(0xFF101215)
val DarkSurface = Color(0xFF1B1F24)
val DarkDivider = Color(0xFF2C3238)