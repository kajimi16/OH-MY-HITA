package com.stupidtree.hita.desktop.portal

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginStatusBanner
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.roundToInt

internal data class PendingBadmintonSlot(
    val court: BadmintonCourt,
    val date: String,
    val slot: BadmintonSlot,
)

@Composable
internal fun BadmintonTabSection(
    uiState: PortalUiState,
    onRefresh: () -> Unit,
    onSelectCourt: (String) -> Unit,
    onOpenBizBrowser: () -> Unit,
    onShowConsent: () -> Unit,
    onBookSlot: (BadmintonCourt, String, BadmintonSlot) -> Unit,
) {
    val t = pluginUiTokens()
    PluginSectionCard(
        title = "校内羽毛球场地查询与预约",
        subtitle = "次日场地每日 08:00 开放 · 提交正式预约需人工完成滑块验证",
        trailing = {
            PluginButton(
                text = "查询场地",
                onClick = onRefresh,
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.loggedIn && !uiState.busy,
            )
            PluginButton(
                text = "官方网页预约",
                onClick = onOpenBizBrowser,
                variant = PluginButtonVariant.OUTLINE,
            )
        },
    ) {
        PluginStatusBanner(
            message = if (uiState.writeConsentAccepted) {
                "已确认写操作风险协议：内置预约需二次弹窗确认并由人工拖动滑块验证。"
            } else {
                "内置预约写操作处于锁定状态：请先阅读并同意写操作风险协议，或使用官方网页预约。"
            },
            tone = if (uiState.writeConsentAccepted) PluginBadgeTone.SUCCESS else PluginBadgeTone.WARNING,
            trailing = if (!uiState.writeConsentAccepted) {
                {
                    PluginButton(
                        text = "查看并同意协议",
                        onClick = onShowConsent,
                        variant = PluginButtonVariant.OUTLINE,
                        height = 28.dp,
                    )
                }
            } else {
                null
            },
        )

        uiState.lastBookingResult?.let { res ->
            PluginStatusBanner(
                message = "最近预约结果：${res.message}${res.applyId?.let { "（单号 $it）" }.orEmpty()}",
                tone = PluginBadgeTone.SUCCESS,
            )
        }

        if (uiState.badmintonCourts.isEmpty()) {
            Text("点击「查询场地」加载羽毛球馆各场地状态。", fontSize = 12.sp, color = t.textMuted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                uiState.badmintonCourts.forEach { court ->
                    val label = if (court.location.isNotBlank()) "${court.name}（${court.location}）" else court.name
                    PluginFilterChip(
                        text = label,
                        selected = court.id == uiState.selectedCourtId,
                        onClick = { onSelectCourt(court.id) },
                        enabled = !uiState.busy,
                    )
                }
            }

            val selectedCourt = uiState.badmintonCourts.firstOrNull { it.id == uiState.selectedCourtId }
            if (selectedCourt != null) {
                uiState.badmintonDays.forEach { day ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(t.subtleSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = day.date,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TnumTextStyle,
                                    color = t.textPrimary,
                                )
                                PluginBadge(
                                    text = if (day.isAvail) "可预约" else "暂未开放",
                                    tone = if (day.isAvail) PluginBadgeTone.SUCCESS else PluginBadgeTone.DANGER,
                                    showDot = true,
                                )
                            }
                            if (day.timeBlocks.isNotEmpty()) {
                                Text(
                                    text = "屏蔽：" + day.timeBlocks.joinToString(", ") { "${it.startTime}-${it.endTime}" },
                                    fontSize = 11.sp,
                                    style = TnumTextStyle,
                                    color = t.textMuted,
                                )
                            }
                        }

                        day.slots.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { slot ->
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .background(t.card, RoundedCornerShape(8.dp))
                                            .border(1.dp, t.border, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${slot.startTime}-${slot.endTime}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TnumTextStyle,
                                                color = t.textPrimary,
                                            )
                                            Text(
                                                text = if (slot.available) "可预约" else (slot.reason ?: "不可约"),
                                                fontSize = 11.sp,
                                                color = if (slot.available) t.successText else t.textMuted,
                                            )
                                        }
                                        PluginButton(
                                            text = "预约",
                                            onClick = { onBookSlot(selectedCourt, day.date, slot) },
                                            variant = if (slot.available) PluginButtonVariant.PRIMARY else PluginButtonVariant.OUTLINE,
                                            enabled = slot.available && !uiState.busy,
                                            height = 28.dp,
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BadmintonBookingConfirmDialog(
    target: PendingBadmintonSlot,
    user: BadmintonUserInfo?,
    profile: PortalUserProfile?,
    captcha: BadmintonCaptchaChallenge?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onOpenBizBrowser: () -> Unit,
    onSaveDraft: (BadmintonBookingPayload) -> Unit,
    onRequestCaptcha: () -> Unit,
    onConfirmWithCaptcha: (BadmintonBookingPayload, String, Int) -> Unit,
) {
    val t = pluginUiTokens()
    var applyName by remember(user, profile) {
        mutableStateOf(user?.name?.ifBlank { profile?.name.orEmpty() } ?: profile?.name.orEmpty())
    }
    var personId by remember(user, profile) {
        mutableStateOf(user?.personId?.ifBlank { profile?.loginName.orEmpty() } ?: profile?.loginName.orEmpty())
    }
    var unitName by remember(user, profile) {
        mutableStateOf(user?.unitName?.ifBlank { profile?.department.orEmpty() } ?: profile?.department.orEmpty())
    }
    var contact by remember(user) { mutableStateOf(user?.contact.orEmpty()) }
    var sliderX by remember(captcha) { mutableStateOf(0f) }

    fun buildPayload() = BadmintonBookingPayload(
        applyName = applyName.trim(),
        personId = personId.trim(),
        applyUnitName = unitName.trim(),
        contact = contact.trim(),
        bdmId = target.court.id,
        bdmName = target.court.name,
        bookingDate = target.date,
        bookingTime = target.slot.bookingTime,
        bookingCategory = "1",
    )

    val formValid = applyName.isNotBlank() && personId.isNotBlank() && unitName.isNotBlank() && contact.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "确认羽毛球场地预约",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "场地：${target.court.name} · ${target.date} ${target.slot.startTime}-${target.slot.endTime}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TnumTextStyle,
                    color = t.textPrimary,
                )
                PluginTextField(
                    value = applyName,
                    onValueChange = { applyName = it },
                    label = "申请人姓名",
                    placeholder = "请输入姓名",
                    height = 36.dp,
                )
                PluginTextField(
                    value = personId,
                    onValueChange = { personId = it },
                    label = "学工号",
                    placeholder = "请输入学工号",
                    height = 36.dp,
                )
                PluginTextField(
                    value = unitName,
                    onValueChange = { unitName = it },
                    label = "所在院系 / 单位",
                    placeholder = "请输入院系或单位",
                    height = 36.dp,
                )
                PluginTextField(
                    value = contact,
                    onValueChange = { contact = it },
                    label = "联系电话",
                    placeholder = "请输入联系电话",
                    height = 36.dp,
                )

                if (captcha != null) {
                    Divider(color = t.border)
                    Text(
                        "请手动拖动滑块对齐拼图缺口：",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.textPrimary,
                    )
                    val bgBitmap = remember(captcha.bgDataUri) { decodeDataUriBitmap(captcha.bgDataUri) }
                    val sliderBitmap = remember(captcha.sliderDataUri) { decodeDataUriBitmap(captcha.sliderDataUri) }
                    if (bgBitmap != null) {
                        Box(
                            modifier = Modifier
                                .width(captcha.width.coerceIn(200, 420).dp)
                                .height(160.dp),
                        ) {
                            Image(
                                bitmap = bgBitmap,
                                contentDescription = "滑块背景",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.FillBounds,
                            )
                            if (sliderBitmap != null) {
                                Image(
                                    bitmap = sliderBitmap,
                                    contentDescription = "滑块拼图",
                                    modifier = Modifier
                                        .offset { IntOffset(sliderX.roundToInt(), captcha.y) }
                                        .width(captcha.blockSize.dp)
                                        .height(captcha.blockSize.dp),
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "滑块坐标（${sliderX.roundToInt()} / ${captcha.width}）",
                            fontSize = 12.sp,
                            style = TnumTextStyle,
                            color = t.textSecondary,
                        )
                    }
                    Slider(
                        value = sliderX,
                        onValueChange = { sliderX = it },
                        valueRange = 0f..captcha.width.coerceAtLeast(100).toFloat(),
                    )
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "取消",
                    onClick = onDismiss,
                    variant = PluginButtonVariant.OUTLINE,
                )
                PluginButton(
                    text = "官方网页预约",
                    onClick = {
                        onDismiss()
                        onOpenBizBrowser()
                    },
                    variant = PluginButtonVariant.SUBTLE,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginButton(
                    text = "暂存草稿",
                    onClick = { onSaveDraft(buildPayload()) },
                    variant = PluginButtonVariant.OUTLINE,
                    enabled = formValid && !busy,
                )
                if (captcha == null) {
                    PluginButton(
                        text = "获取人工滑块",
                        onClick = onRequestCaptcha,
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = formValid && !busy,
                    )
                } else {
                    PluginButton(
                        text = "提交确认预约",
                        onClick = { onConfirmWithCaptcha(buildPayload(), captcha.token, sliderX.roundToInt()) },
                        variant = PluginButtonVariant.PRIMARY,
                        enabled = formValid && !busy,
                    )
                }
            }
        },
    )
}

private fun decodeDataUriBitmap(dataUri: String): ImageBitmap? {
    val clean = dataUri.trim()
    if (clean.isEmpty()) return null
    val base64Part = clean.substringAfter("base64,", clean)
    return runCatching {
        val bytes = Base64.getDecoder().decode(base64Part)
        ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
    }.getOrNull()
}
