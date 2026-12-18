package com.water.widget.campus

import com.water.widget.ui.StarNativeHeader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.water.widget.ui.WaterShapeTokens

/**
 * 校园账号登录页。
 *
 * 只做三件事：输手机号 → 发码 → 输码登录。登录成功后门锁自动落库，
 * 首页开关与通知栏磁贴立刻可用。
 *
 * 刻意不做的：学校选择、密码登录、微信授权、身份绑定 ——
 * 那些是校方中继链路的步骤，官方直连不需要。
 */
@Composable
fun OfficialLoginScreen(
    state: OfficialLoginUiState,
    onPhoneChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onSendCode: () -> Unit,
    onLogin: () -> Unit,
    onRetryWithAnotherPhone: () -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 20.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = topPadding, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        StarNativeHeader("校园账号登录", onBack)
        Text(
            text = state.intro,
            fontSize = 13.sp,
            color = colors.onSurfaceVariant
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = WaterShapeTokens.card,
            colors = CardDefaults.cardColors(containerColor = colors.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = state.phone,
                    onValueChange = onPhoneChange,
                    label = { Text("手机号") },
                    placeholder = { Text("校园账号绑定的手机号") },
                    singleLine = true,
                    enabled = !state.busy && !state.done,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!state.codeSent) {
                    Button(
                        onClick = onSendCode,
                        enabled = state.canSendCode,
                        shape = WaterShapeTokens.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.onPrimary
                            )
                        } else {
                            Text("获取验证码")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = state.code,
                        onValueChange = onCodeChange,
                        label = { Text("短信验证码") },
                        singleLine = true,
                        enabled = !state.busy && !state.done,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = onLogin,
                        enabled = state.canLogin,
                        shape = WaterShapeTokens.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.onPrimary
                            )
                        } else {
                            Text("登录并绑定门锁")
                        }
                    }
                }
            }
        }

        if (state.message.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = WaterShapeTokens.card,
                colors = CardDefaults.cardColors(
                    containerColor = if (state.messageIsError) {
                        colors.errorContainer
                    } else {
                        colors.secondaryContainer
                    }
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (state.messageIsError) {
                            Icons.Default.Lock
                        } else {
                            Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        tint = if (state.messageIsError) {
                            colors.onErrorContainer
                        } else {
                            colors.onSecondaryContainer
                        }
                    )
                    Text(
                        text = state.message,
                        modifier = Modifier.padding(start = 10.dp),
                        fontSize = 13.sp,
                        color = if (state.messageIsError) {
                            colors.onErrorContainer
                        } else {
                            colors.onSecondaryContainer
                        }
                    )
                }
            }
        }

        if (state.rejections.isNotEmpty()) {
            // 有锁但字段不合格：如实列出原因，而不是笼统说「部分失败」
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = WaterShapeTokens.card,
                colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "以下门锁暂不可用",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant
                    )
                    state.rejections.forEach { reason ->
                        Text(
                            text = "· $reason",
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (state.done) {
            OutlinedButton(
                onClick = onRetryWithAnotherPhone,
                shape = WaterShapeTokens.card,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("换一个手机号登录")
            }
            Text(
                text = "门锁已保存到本地。回到首页拨动「宿舍门锁」开关即可开门，通知栏磁贴同样可用。",
                fontSize = 12.sp,
                color = colors.onSurfaceVariant
            )
        }

        // 原来放在设置页的「开门磁贴」说明收到这里：
        // 设置页已合并成单个「宿舍门禁」入口，磁贴的使用方法与失效处理需要有个落点。
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = WaterShapeTokens.card,
            colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "通知栏一键开门",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = "下拉通知栏 → 点「编辑」→ 把「开宿舍门」拖进面板，之后点一下就能开门。",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = "应用升级后磁贴会失效（点了没反应），把它移除再拖回来一次即可。",
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant
                )
            }
        }

        // 换锁无需额外入口：重新登录一次即可，官方接口会下发新的 authKey。
    }
}
