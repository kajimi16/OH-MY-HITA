package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Checkbox
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszWebLoginFactory
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI

@Composable
internal fun AccessDialog(
    value: QueryAccess,
    webLogin: DesktopWebLoginService? = null,
    onDismiss: () -> Unit,
    onSave: (QueryAccess) -> Unit,
) {
    val t = pluginUiTokens()
    var eas by remember { mutableStateOf(value.eas) }
    var easWebCookie by remember { mutableStateOf(value.easWebCookie) }
    var easWebProxy by remember { mutableStateOf(value.easWebProxy) }
    var portal by remember { mutableStateOf(value.portal) }
    var gateway by remember { mutableStateOf(value.gateway) }
    var loginBusy by remember { mutableStateOf(false) }
    var loginStatus by remember { mutableStateOf<String?>(null) }
    val dialogScope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = t.card,
        contentColor = t.textPrimary,
        title = {
            Text("连接校园服务", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "只使用你已授权的会话。输入仅留在本面板内存，不写入磁盘。",
                    fontSize = 12.sp,
                    color = t.textSecondary,
                )
                PluginTextField(
                    value = eas,
                    onValueChange = { if (it.length <= 4096) eas = it },
                    label = "空教室：教务应用会话（mjw）",
                    placeholder = "自动同步或粘贴 Bearer 令牌",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Divider(color = t.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { easWebProxy = !easWebProxy; loginStatus = null },
                ) {
                    Checkbox(easWebProxy, { easWebProxy = it; loginStatus = null })
                    Text("借用详情使用校外代理（jw-hitsz-edu-cn）", fontSize = 13.sp, color = t.textPrimary)
                }
                PluginTextField(
                    value = easWebCookie,
                    onValueChange = { if (it.length <= 4096) easWebCookie = it },
                    label = "借用人/原因详情：网页教务 Cookie（jw.hitsz.edu.cn）",
                    placeholder = "一键弹窗登录或粘贴 SESSION / JSESSIONID Cookie",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = if (loginBusy) "等待登录…" else "一键弹窗登录网页教务",
                            variant = PluginButtonVariant.OUTLINE,
                            enabled = !loginBusy,
                            onClick = {
                                loginBusy = true
                                loginStatus = "正在打开网页教务独立登录窗…"
                                val useProxy = easWebProxy
                                dialogScope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) {
                                            webLogin.login(buildEasWebLoginRequest(useProxy))
                                        }
                                        when (res) {
                                            is DesktopWebLoginResult.Completed -> {
                                                easWebCookie = res.cookies.entries
                                                    .filter { (k, v) -> k in EAS_WEB_COOKIE_NAMES && v.isNotBlank() }
                                                    .joinToString("; ") { "${it.key}=${it.value}" }
                                                loginStatus = "已自动捕获网页教务 Cookie，点击「应用」生效。"
                                            }
                                            DesktopWebLoginResult.Cancelled -> loginStatus = "已取消网页教务登录。"
                                            is DesktopWebLoginResult.Unavailable -> loginStatus = res.reason
                                            is DesktopWebLoginResult.Failed -> loginStatus = res.reason
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } finally {
                                        loginBusy = false
                                    }
                                }
                            },
                        )
                    }
                }
                Divider(color = t.border)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { gateway = !gateway; portal = ""; loginStatus = null },
                ) {
                    Checkbox(gateway, { gateway = it; portal = ""; loginStatus = null })
                    Text("使用学校 aTrust 图书馆入口", fontSize = 13.sp, color = t.textPrimary)
                }
                PluginTextField(
                    value = portal,
                    onValueChange = { if (it.length <= 4096) portal = it },
                    label = "图书馆：所选门户的会话",
                    placeholder = "点击下方一键登录或粘贴门户 Cookie",
                    height = 36.dp,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (webLogin?.available == true) {
                        PluginButton(
                            text = if (loginBusy) "等待登录…" else "一键弹窗登录图书馆",
                            variant = PluginButtonVariant.PRIMARY,
                            enabled = !loginBusy,
                            onClick = {
                                loginBusy = true
                                loginStatus = "正在打开图书馆独立登录窗…"
                                val currentGateway = gateway
                                dialogScope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) {
                                            webLogin.login(buildLibraryLoginRequest(currentGateway))
                                        }
                                        when (res) {
                                            is DesktopWebLoginResult.Completed -> {
                                                portal = res.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                                                loginStatus = "已自动捕获图书馆会话，点击「应用」生效。"
                                            }
                                            DesktopWebLoginResult.Cancelled -> loginStatus = "已取消独立登录。"
                                            is DesktopWebLoginResult.Unavailable -> loginStatus = res.reason
                                            is DesktopWebLoginResult.Failed -> loginStatus = res.reason
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } finally {
                                        loginBusy = false
                                    }
                                }
                            },
                        )
                    }
                    PluginButton(
                        text = "在浏览器打开图书馆门户",
                        variant = PluginButtonVariant.OUTLINE,
                        enabled = !loginBusy,
                        onClick = { browse(libraryOrigin(gateway)) },
                    )
                }
                loginStatus?.let { Text(it, fontSize = 12.sp, color = t.textSecondary) }
            }
        },
        confirmButton = {
            Row(modifier = Modifier.padding(end = 8.dp, bottom = 8.dp)) {
                PluginButton(
                    text = "应用",
                    variant = PluginButtonVariant.PRIMARY,
                    enabled = !loginBusy,
                    onClick = { onSave(QueryAccess(eas, portal, gateway, easWebCookie, easWebProxy)) },
                )
            }
        },
        dismissButton = {
            Row(
                modifier = Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginButton(
                    text = "清除会话",
                    variant = PluginButtonVariant.DANGER_OUTLINE,
                    enabled = !loginBusy,
                    onClick = { onSave(QueryAccess()) },
                )
                PluginButton(
                    text = "取消",
                    variant = PluginButtonVariant.GHOST,
                    enabled = !loginBusy,
                    onClick = onDismiss,
                )
            }
        },
    )
}

internal fun buildEasWebLoginRequest(proxy: Boolean): DesktopWebLoginRequest =
    HitszWebLoginFactory.buildWebLoginRequest(
        if (proxy) HitszEasEndpointMode.PROXY else HitszEasEndpointMode.DIRECT,
    )

internal fun buildLibraryLoginRequest(gateway: Boolean): DesktopWebLoginRequest {
    val host = if (gateway) LIBRARY_GATEWAY else LIBRARY_HOST
    return DesktopWebLoginRequest(
        title = if (gateway) "图书馆（aTrust）· 一键登录" else "大学城图书馆 · 一键登录",
        entryUrl = "${libraryOrigin(gateway)}/space-reservation-fg/?locale=zh_CN",
        targetHosts = setOf(host),
        targetPathPrefixes = setOf("/space-reservation-fg"),
        blockedPathSubstrings = setOf("channelauth", "authserver", "/login"),
        cookieDomains = if (gateway) setOf(host, "hitsz.edu.cn") else setOf(host),
        requiredCookieNames = setOf("pima.space-reservation-fg.sid"),
        allowedCookieNames = if (gateway) emptySet() else setOf("pima.space-reservation-fg.sid"),
        requireSecureCookies = false,
    )
}

private fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url)) }
}
