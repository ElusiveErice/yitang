package cn.yitang.tripbook.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable

/**
 * 全 App 输入框统一的配色。
 *
 * 【为什么必须显式给】
 * 主题里的 `outline` 是「分割线色」（很浅的灰）。OutlinedTextField 默认拿它画边框，
 * 于是没聚焦时那一圈几乎看不见——用户看到的是一块空白的区域，
 * 不是「这里可以输入」。弹窗里尤其明显：底色本身就浅，框和背景糊成一片。
 *
 * 这里把未聚焦的边框提到「正文灰 45%」：够看出边界，又不至于抢过内容。
 * 聚焦时回到主色，这是 M3 的常规语义，不用改。
 *
 * 把这一份放公共位置而不是每处各写一遍：输入框散在设置、激活页、详情页三个文件里，
 * 各写各的迟早会漂——有的深一点、有的浅一点，看起来像三个不同的 App。
 */
@Composable
internal fun yiTangFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
    // 容器统一成 surface：输入框常常出现在白底弹窗上，如果容器透明，
    // 边框一淡就彻底糊进背景，看不出这里能点
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    // 未聚焦时 label 也跟着淡一点点，但要比边框实：它是「这个框叫什么」的唯一线索
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary
)
