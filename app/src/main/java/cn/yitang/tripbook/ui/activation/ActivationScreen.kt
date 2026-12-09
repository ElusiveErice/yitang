package cn.yitang.tripbook.ui.activation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.yitang.tripbook.ui.yiTangFieldColors

/**
 * 激活页：装好 App 后看到的第一屏，输对验证码才进得去。
 *
 * 【为什么只放一个输入框】
 * 这一页对着的是一辈子只用过微信的人。不要注册、不要账号、不要「跳过」。
 * 一个字都不解释清楚的地方，父亲就会打电话来问——所以那行小字必须写明白
 * 「只需输入一次」「问家里人要」。
 *
 * 【为什么提示里不说码长、不说组成】
 * 这页可能被别人看到。写「12 位小写字母和数字」等于把搜索空间缩小一个量级。
 *
 * 【为什么错误时清空输入框】
 * 错一次多半是整串粘错了，留着旧的只会让人逐字比对、越改越乱。清空重输更快。
 *
 * 【v12：多一个「你叫什么」】
 * 名字要和激活码一起填的原因不是技术，是「只有这一次机会」：
 * 这一页一关就再也见不到了（激活标记存在本机），
 * 让人以后再翻设置去起名，十有八九就那么一直叫「手机-7F3A」了。
 * 而这个名字会出现在另一台手机的冲突卡片上，父母得认得出是谁记的。
 */
@Composable
fun ActivationScreen(
    input: String,
    name: String,
    error: String?,
    checking: Boolean,
    onInputChange: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "账本",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(Modifier.height(10.dp))

            Text(
                // 有两个框了，标题就不能只说「请输入激活码」
                text = "填一次，以后不用再填",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(36.dp))

            // 名字在前、激活码在后：名字是他自己一眼能答的，先答简单的，
            // 再去掏那张写着激活码的纸条
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("用户名") },
                // 不限键盘类型、不关自动纠错：中文名字要能正常打出来。
                // 占位文案也不写「爸 / 妈」——这台手机也可能就是你自己在用
                placeholder = { Text("请输入用户名") },
                supportingText = { Text("记的账上会显示这个名字，以后能在设置里改") },
                singleLine = true,
                enabled = !checking,
                shape = RoundedCornerShape(12.dp),
                colors = yiTangFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
            )

            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("激活码") },
                singleLine = true,
                isError = error != null,
                enabled = !checking,
                shape = RoundedCornerShape(12.dp),
                colors = yiTangFieldColors(),
                // 不让键盘自动大写、不自动纠错：这串码里没有需要「猜」的词
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() })
            )

            // 固定高度占位，出错时下面按钮不会跳上去
            Spacer(Modifier.height(10.dp))
            Text(
                text = error.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))

            Button(
                onClick = onSubmit,
                enabled = !checking && input.isNotBlank() && name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("进入", style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(Modifier.height(28.dp))

            Text(
                text = "激活码只需输入这一次。\n没有的话，问家里要一下。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
