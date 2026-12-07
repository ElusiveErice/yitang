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
// 未收用红、已收用绿（v16 改的）：红在这里不是「出错了」，是「这笔钱还悬着」，
// 和账本上划红圈的直觉一致；淡到什么程度才不刺眼是调过的——铺满整屏也不至于看成报警。
val UnreceivedCard = Color(0xFFFDF4F3)   // 整趟还有钱没到：卡片底
val UnreceivedRow = Color(0xFFFBE6E3)    // 单段没收到：段落行底
val ReceivedCard = Color(0xFFF4FAF5)     // 整趟收齐了：卡片底
val ReceivedRow = Color(0xFFE9F5EB)      // 单段收到了：段落行底

// 暗色主题下同样四档，改成深底 + 亮字。
// 浅色那套直接搬进暗色界面会变成一块块白斑，上面的浅灰字就看不清了。
val DarkUnreceivedCard = Color(0xFF2C1F1E)
val DarkUnreceivedRow = Color(0xFF3E2A27)
val DarkReceivedCard = Color(0xFF1F2A21)
val DarkReceivedRow = Color(0xFF2A392C)
val DarkRedText = Color(0xFFEF9A9A)
val DarkGreenText = Color(0xFF8CC98F)

val DarkBackground = Color(0xFF101215)
val DarkSurface = Color(0xFF1B1F24)
val DarkDivider = Color(0xFF2C3238)