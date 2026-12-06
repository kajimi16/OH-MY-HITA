package com.stupidtree.hita.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.data.DesktopConfig
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszStudentProfile
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import com.stupidtree.hita.desktop.host.RegisteredDesktopPanel
import org.jetbrains.skia.Image as SkiaImage
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Locale
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

private enum class AccountLoginMethod(val label: String) {
    CREDENTIALS("学号密码直连"),
    WEB_POPUP("一键弹窗登录"),
    MANUAL_COOKIE("手动 Cookie"),
}

private val EAS_REUSE_PLUGIN_DESCRIPTIONS = linkedMapOf(
    "com.stupidtree.hita.desktop.eas.hitsz" to "学期课表拉取与同步",
    "com.stupidtree.hita.desktop.score" to "成绩单与绩点统计",
    "com.stupidtree.hita.desktop.eas.advanced" to "培养方案与选课工具",
    "com.stupidtree.hita.desktop.campus" to "空教室与校园生活服务",
    "com.stupidtree.hita.desktop.resources" to "课程资料与教学资源",
    "com.stupidtree.hita.desktop.career" to "校园招聘与宣讲会",
)

private val AVATAR_IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".bmp", ".gif")

/**
 * 桌面端圆形用户头像（支持自定义 PNG/JPEG 字节解码，未设置时展示向量人像兜底）。
 */
@Composable
internal fun DesktopUserAvatar(
    avatar: AvatarImageData?,
    displayName: String,
    connected: Boolean,
    size: Dp = 32.dp,
    showStatusDot: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val bitmap = remember(avatar?.version) {
        avatar?.bytes?.let { encoded ->
            runCatching { SkiaImage.makeFromEncoded(encoded).toComposeImageBitmap() }.getOrNull()
        }
    }
    val ringColor = if (connected) palette.primary.copy(alpha = 0.45f) else palette.borderStrong
    val fallbackBg = if (connected) palette.primarySoft else palette.subtleSurface
    val fallbackFg = if (connected) palette.primary else palette.textSecondary

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(fallbackBg, CircleShape)
                .border(1.dp, ringColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            } else {
                Icon(
                    imageVector = DesktopIcons.User,
                    contentDescription = displayName,
                    tint = fallbackFg,
                    modifier = Modifier.size((size.value * 0.52f).dp),
                )
            }
        }
        if (showStatusDot) {
            val dotSize = if (size >= 56.dp) 10.dp else 8.dp
            val dotColor = if (connected) palette.successDot else palette.textMuted
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize + 3.dp)
                    .background(palette.canvas, CircleShape)
                    .padding(1.5.dp)
                    .background(dotColor, CircleShape),
            )
        }
    }
}

/**
 * 侧边栏底部个人资料与校园账号入口行（无重边框，遵循 Linear / Notion 轻盈风格）。
 */
@Composable
internal fun SidebarUserProfileCard(
    accountState: DesktopAccountUiState,
    collapsed: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    val connected = accountState.loggedIn && !accountState.sessionExpired
    val shape = RoundedCornerShape(10.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> palette.selectedSurface
        hovered -> palette.hoverSurface
        else -> Color.Transparent
    }
    val statusDotColor = when {
        connected -> palette.successDot
        accountState.sessionExpired -> palette.warningDot
        else -> palette.textMuted
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(if (collapsed) 38.dp else 50.dp)
            .clip(shape)
            .background(bg, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (collapsed) 0.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(10.dp),
    ) {
        DesktopUserAvatar(
            avatar = accountState.avatarData,
            displayName = accountState.effectiveDisplayName(),
            connected = connected,
            size = 32.dp,
            showStatusDot = true,
        )
        if (!collapsed) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = accountState.effectiveDisplayName(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) palette.primary else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(statusDotColor, CircleShape),
                    )
                    Text(
                        text = accountState.effectiveSubtitle(),
                        fontSize = 11.sp,
                        color = if (accountState.sessionExpired) palette.warningText else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = DesktopIcons.ChevronRight,
                contentDescription = "打开校园账号与个人资料",
                tint = if (selected) palette.primary else palette.textMuted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * 校园账号与个人资料主视图（位于右侧单一内嵌工作区画布中）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopAccountView(
    controller: DesktopAccountController,
    installedPlugins: List<InstalledPluginInfo>,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var uiState by remember(controller) { mutableStateOf(controller.currentState()) }

    DisposableEffect(controller) {
        val unsubscribe = controller.addListener { next ->
            if (SwingUtilities.isEventDispatchThread()) {
                uiState = next
            } else {
                SwingUtilities.invokeLater { uiState = next }
            }
        }
        onDispose { unsubscribe() }
    }

    var nicknameInput by remember(controller) { mutableStateOf(uiState.nickname) }
    var bioInput by remember(controller) { mutableStateOf(uiState.bio) }
    LaunchedEffect(uiState.nickname, uiState.bio) {
        nicknameInput = uiState.nickname
        bioInput = uiState.bio
    }

    var loginMethod by remember { mutableStateOf(AccountLoginMethod.CREDENTIALS) }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var revealPassword by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var revealCookie by remember { mutableStateOf(false) }
    var showSwitchAccount by remember { mutableStateOf(false) }
    var clearBrowserOnLogout by remember { mutableStateOf(false) }
    var pendingCropSource by remember { mutableStateOf<LoadedAvatarSource?>(null) }

    val connected = uiState.loggedIn && !uiState.sessionExpired
    LaunchedEffect(connected) {
        if (connected) {
            passwordInput = ""
            cookieInput = ""
            showSwitchAccount = false
        }
    }

    pendingCropSource?.let { cropSource ->
        AvatarCropDialog(
            source = cropSource,
            onPickAnother = {
                pickAvatarImageFile()?.let { file ->
                    controller.prepareAvatarCrop(file).onSuccess { loaded ->
                        pendingCropSource = loaded
                    }
                }
            },
            onConfirm = { cropSpec ->
                controller.uploadAvatar(cropSource.file, cropSpec)
                pendingCropSource = null
            },
            onDismiss = { pendingCropSource = null },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // (a) 个人资料与头像 Hero 卡片
            ProfileHeroCard(
                uiState = uiState,
                connected = connected,
                nicknameInput = nicknameInput,
                bioInput = bioInput,
                onNicknameChange = { nicknameInput = it.take(32) },
                onBioChange = { bioInput = it.take(80) },
                onPickAvatar = {
                    pickAvatarImageFile()?.let { file ->
                        controller.prepareAvatarCrop(file).onSuccess { loaded ->
                            pendingCropSource = loaded
                        }
                    }
                },
                onResetAvatar = { controller.resetAvatar() },
                onSaveProfile = { controller.updateProfile(nicknameInput, bioInput) },
            )

            // (b) 统一深圳教务登录与会话状态卡片
            UnifiedEasSessionCard(
                uiState = uiState,
                connected = connected,
                showSwitchAccount = showSwitchAccount,
                loginMethod = loginMethod,
                usernameInput = usernameInput,
                passwordInput = passwordInput,
                revealPassword = revealPassword,
                cookieInput = cookieInput,
                revealCookie = revealCookie,
                clearBrowserOnLogout = clearBrowserOnLogout,
                onSelectLoginMethod = { loginMethod = it },
                onSelectEndpointMode = { controller.selectEndpointMode(it) },
                onUsernameChange = { usernameInput = it },
                onPasswordChange = { passwordInput = it },
                onToggleRevealPassword = { revealPassword = !revealPassword },
                onCookieChange = { cookieInput = it },
                onToggleRevealCookie = { revealCookie = !revealCookie },
                onSubmitCredentials = {
                    val user = usernameInput
                    val pass = passwordInput
                    passwordInput = ""
                    controller.loginWithCredentials(user, pass)
                },
                onSubmitWebPopup = { controller.loginWithWebPopup() },
                onSubmitCookie = {
                    val raw = cookieInput
                    cookieInput = ""
                    controller.loginWithCookie(raw)
                },
                onRefreshSession = { controller.refreshSession() },
                onRequestSwitchAccount = { showSwitchAccount = true },
                onCancelSwitchAccount = { showSwitchAccount = false },
                onToggleClearBrowserOnLogout = { clearBrowserOnLogout = !clearBrowserOnLogout },
                onLogout = {
                    passwordInput = ""
                    cookieInput = ""
                    val clearProfile = clearBrowserOnLogout
                    clearBrowserOnLogout = false
                    controller.logout(clearBrowserProfile = clearProfile)
                },
            )

            // (c) 跨扩展自动复用状态卡片
            CrossPluginReuseCard(
                installedPlugins = installedPlugins,
                connected = connected,
            )

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ProfileHeroCard(
    uiState: DesktopAccountUiState,
    connected: Boolean,
    nicknameInput: String,
    bioInput: String,
    onNicknameChange: (String) -> Unit,
    onBioChange: (String) -> Unit,
    onPickAvatar: () -> Unit,
    onResetAvatar: () -> Unit,
    onSaveProfile: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val avatarInteraction = remember { MutableInteractionSource() }
    val avatarHovered by avatarInteraction.collectIsHoveredAsState()
    val profileDirty = nicknameInput.trim() != uiState.nickname || bioInput.trim() != uiState.bio

    DesktopCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .hoverable(avatarInteraction)
                        .clickable(
                            enabled = !uiState.busy,
                            interactionSource = avatarInteraction,
                            indication = null,
                            onClick = onPickAvatar,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    DesktopUserAvatar(
                        avatar = uiState.avatarData,
                        displayName = uiState.effectiveDisplayName(),
                        connected = connected,
                        size = 76.dp,
                        showStatusDot = true,
                    )
                    if (avatarHovered && !uiState.busy) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.42f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = DesktopIcons.Camera,
                                contentDescription = "更换头像",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = uiState.effectiveDisplayName(),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        when {
                            connected -> DesktopBadge(
                                text = "已连接",
                                accent = palette.successText,
                                backgroundColor = palette.successBg,
                                dotColor = palette.successDot,
                            )
                            uiState.sessionExpired -> DesktopBadge(
                                text = "会话待续期",
                                accent = palette.warningText,
                                backgroundColor = palette.warningBg,
                                dotColor = palette.warningDot,
                            )
                            else -> DesktopBadge(
                                text = "未连接教务",
                                accent = palette.textSecondary,
                                backgroundColor = palette.subtleSurface,
                                dotColor = palette.textMuted,
                            )
                        }
                    }

                    Text(
                        text = uiState.effectiveSubtitle(),
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DesktopSecondaryButton(
                            text = "更换头像",
                            icon = DesktopIcons.Camera,
                            enabled = !uiState.busy,
                            onClick = onPickAvatar,
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                        )
                        if (uiState.avatarData != null) {
                            DesktopGhostButton(
                                text = "恢复默认",
                                enabled = !uiState.busy,
                                onClick = onResetAvatar,
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(palette.border),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DesktopTextField(
                    value = nicknameInput,
                    onValueChange = onNicknameChange,
                    label = "显示昵称",
                    placeholder = "留空则使用教务姓名",
                    enabled = !uiState.busy,
                    height = 34.dp,
                    modifier = Modifier.weight(1f),
                )
                DesktopTextField(
                    value = bioInput,
                    onValueChange = onBioChange,
                    label = "个性签名 / 专业班级",
                    placeholder = "例如：计算机科学与技术 · 2023级",
                    enabled = !uiState.busy,
                    height = 34.dp,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "昵称、签名与头像均保存在本地设备，可随时修改或重置。",
                    fontSize = 11.5.sp,
                    color = palette.textMuted,
                    modifier = Modifier.weight(1f),
                )
                DesktopPrimaryButton(
                    text = "保存资料",
                    icon = DesktopIcons.Check,
                    enabled = !uiState.busy && profileDirty,
                    onClick = onSaveProfile,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnifiedEasSessionCard(
    uiState: DesktopAccountUiState,
    connected: Boolean,
    showSwitchAccount: Boolean,
    loginMethod: AccountLoginMethod,
    usernameInput: String,
    passwordInput: String,
    revealPassword: Boolean,
    cookieInput: String,
    revealCookie: Boolean,
    clearBrowserOnLogout: Boolean,
    onSelectLoginMethod: (AccountLoginMethod) -> Unit,
    onSelectEndpointMode: (HitszEasEndpointMode) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onToggleRevealPassword: () -> Unit,
    onCookieChange: (String) -> Unit,
    onToggleRevealCookie: () -> Unit,
    onSubmitCredentials: () -> Unit,
    onSubmitWebPopup: () -> Unit,
    onSubmitCookie: () -> Unit,
    onRefreshSession: () -> Unit,
    onRequestSwitchAccount: () -> Unit,
    onCancelSwitchAccount: () -> Unit,
    onToggleClearBrowserOnLogout: () -> Unit,
    onLogout: () -> Unit,
) {
    val palette = DesktopDesign.palette

    DesktopCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DesktopAsyncProgressLine(busy = uiState.busy)

            if (uiState.busy && !uiState.busyMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.Clock,
                    text = uiState.busyMessage,
                    accent = palette.infoText,
                    backgroundColor = palette.infoBg,
                    borderColor = palette.primaryBorder,
                )
            } else if (!uiState.errorMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.AlertCircle,
                    text = uiState.errorMessage,
                    accent = palette.dangerText,
                    backgroundColor = palette.dangerBg,
                    borderColor = palette.danger.copy(alpha = 0.35f),
                )
            } else if (!uiState.infoMessage.isNullOrBlank()) {
                AccountInlineBanner(
                    icon = DesktopIcons.CheckCircle,
                    text = uiState.infoMessage,
                    accent = palette.infoText,
                    backgroundColor = palette.infoBg,
                    borderColor = palette.primaryBorder,
                )
            }

            if (!connected || showSwitchAccount) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(palette.primarySoft, RoundedCornerShape(9.dp))
                            .border(1.dp, palette.primaryBorder, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = DesktopIcons.ShieldCheck,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = when {
                                uiState.sessionExpired -> "教务会话已过期，请重新验证"
                                showSwitchAccount -> "切换或重新登录校园账号"
                                else -> "连接深圳教务统一身份认证"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "登录后自动同步至全站支持教务会话的扩展，密码仅用于本次鉴权，绝不明文保存。",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    if (showSwitchAccount && connected) {
                        DesktopGhostButton(
                            text = "取消",
                            enabled = !uiState.busy,
                            onClick = onCancelSwitchAccount,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopSegmentedControl(
                        items = AccountLoginMethod.entries.map { it to it.label },
                        selected = loginMethod,
                        onSelect = { if (!uiState.busy) onSelectLoginMethod(it) },
                    )
                    EndpointChannelSelector(
                        selected = uiState.endpointMode,
                        enabled = !uiState.busy,
                        onSelect = onSelectEndpointMode,
                    )
                }

                when (loginMethod) {
                    AccountLoginMethod.CREDENTIALS -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            DesktopTextField(
                                value = usernameInput,
                                onValueChange = onUsernameChange,
                                label = "学号",
                                placeholder = "请输入学号",
                                enabled = !uiState.busy,
                                height = 36.dp,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            DesktopAccountSecretField(
                                value = passwordInput,
                                onValueChange = onPasswordChange,
                                label = "统一身份认证密码",
                                placeholder = "请输入密码",
                                revealed = revealPassword,
                                onToggleReveal = onToggleRevealPassword,
                                enabled = !uiState.busy,
                                height = 36.dp,
                                onSubmit = {
                                    if (!uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank()) {
                                        onSubmitCredentials()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "直连移动教务入口验证身份，校内与校外网络均可直接使用。",
                                fontSize = 11.5.sp,
                                color = palette.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            DesktopPrimaryButton(
                                text = "登录并全站同步",
                                icon = DesktopIcons.ShieldCheck,
                                enabled = !uiState.busy && usernameInput.isNotBlank() && passwordInput.isNotBlank(),
                                onClick = onSubmitCredentials,
                            )
                        }
                    }

                    AccountLoginMethod.WEB_POPUP -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (uiState.webLoginAvailable) {
                                    "将打开受隔离的 ${uiState.webLoginBrowserName ?: "系统浏览器"} 登录窗口（${endpointShortLabel(uiState.endpointMode)}），完成统一身份认证后自动回传并全站同步。"
                                } else {
                                    "当前未检测到可用的 Edge / Chrome / Chromium 浏览器，请改用「学号密码直连」或「手动 Cookie」。"
                                },
                                fontSize = 12.5.sp,
                                color = if (uiState.webLoginAvailable) palette.textSecondary else palette.warningText,
                            )
                            if (uiState.hasSharedBrowserProfile) {
                                Text(
                                    text = "已保留上次网页登录态，弹窗后通常可免密自动完成认证。",
                                    fontSize = 11.5.sp,
                                    color = palette.successText,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            DesktopPrimaryButton(
                                text = "登录并全站同步",
                                icon = DesktopIcons.ExternalOpen,
                                enabled = !uiState.busy && uiState.webLoginAvailable,
                                onClick = onSubmitWebPopup,
                            )
                        }
                    }

                    AccountLoginMethod.MANUAL_COOKIE -> {
                        DesktopAccountSecretField(
                            value = cookieInput,
                            onValueChange = onCookieChange,
                            label = "教务 Cookie（${endpointShortLabel(uiState.endpointMode)}）",
                            placeholder = "粘贴 JSESSIONID=...; route=... 或 SESSION=...",
                            revealed = revealCookie,
                            onToggleReveal = onToggleRevealCookie,
                            enabled = !uiState.busy,
                            height = 36.dp,
                            onSubmit = {
                                if (!uiState.busy && cookieInput.isNotBlank()) {
                                    onSubmitCookie()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "仅提取所需教务会话字段进行校验与本地加密保存，不会输出原始 Cookie。",
                                fontSize = 11.5.sp,
                                color = palette.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            DesktopPrimaryButton(
                                text = "登录并全站同步",
                                icon = DesktopIcons.ShieldCheck,
                                enabled = !uiState.busy && cookieInput.isNotBlank(),
                                onClick = onSubmitCookie,
                            )
                        }
                    }
                }
            } else {
                // 已登录已认证学生信息卡片
                val channelBadgeText = when {
                    uiState.usingMobileToken -> "移动教务直连"
                    uiState.endpointMode == HitszEasEndpointMode.PROXY -> "校外代理通道"
                    else -> "校内教务直连"
                }
                val hasRealProfile = !isPlaceholderEasProfile(
                    HitszStudentProfile(
                        displayName = uiState.easDisplayName.orEmpty(),
                        maskedStudentId = uiState.maskedStudentId,
                        school = uiState.department,
                        studentType = uiState.studentType,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopBadge(
                        text = "已连接全局教务",
                        accent = palette.successText,
                        backgroundColor = palette.successBg,
                        dotColor = palette.successDot,
                    )
                    DesktopBadge(
                        text = channelBadgeText,
                        accent = palette.infoText,
                        backgroundColor = palette.infoBg,
                    )
                    Spacer(Modifier.weight(1f))
                    uiState.verifiedAtText?.takeIf { it.isNotBlank() }?.let { verified ->
                        Text(
                            text = "校验于 $verified",
                            fontSize = 11.5.sp,
                            style = TabularNumeralStyle,
                            color = palette.textMuted,
                        )
                    }
                }

                if (hasRealProfile) {
                    val infoItems = listOf(
                        "姓名" to (uiState.easDisplayName?.takeIf { it.isNotBlank() } ?: "已认证学生"),
                        "学号" to (uiState.maskedStudentId?.takeIf { it.isNotBlank() } ?: "—"),
                        "院系" to (uiState.department?.takeIf { it.isNotBlank() } ?: "—"),
                        "培养层次" to (uiState.studentType?.takeIf { it.isNotBlank() } ?: "—"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        infoItems.forEach { (label, value) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    color = palette.textMuted,
                                )
                                Text(
                                    text = value,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TabularNumeralStyle,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = DesktopIcons.ShieldCheck,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "已通过教务会话认证并自动共享给下方扩展；如需同步显示完整姓名、学号与院系，可点击「切换 / 重登」使用学号密码直连。",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopSecondaryButton(
                        text = "刷新校验",
                        icon = DesktopIcons.Refresh,
                        enabled = !uiState.busy,
                        onClick = onRefreshSession,
                    )
                    DesktopSecondaryButton(
                        text = "切换 / 重登",
                        icon = DesktopIcons.User,
                        enabled = !uiState.busy,
                        onClick = onRequestSwitchAccount,
                    )
                    Spacer(Modifier.weight(1f))
                    if (uiState.hasSharedBrowserProfile) {
                        Row(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !uiState.busy, onClick = onToggleClearBrowserOnLogout)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesktopCheckBoxSquare(checked = clearBrowserOnLogout)
                            Text(
                                text = "同时清除浏览器登录态",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                            )
                        }
                    }
                    DesktopSecondaryButton(
                        text = "退出登录",
                        icon = DesktopIcons.LogOut,
                        accent = palette.dangerText,
                        enabled = !uiState.busy,
                        onClick = onLogout,
                    )
                }
            }
        }
    }
}

@Composable
private fun CrossPluginReuseCard(
    installedPlugins: List<InstalledPluginInfo>,
    connected: Boolean,
) {
    val palette = DesktopDesign.palette
    val installedById = remember(installedPlugins) {
        installedPlugins.associateBy { it.record.id.trim() }
    }
    val supportedInstalled = remember(installedById) {
        EAS_REUSE_PLUGIN_DESCRIPTIONS.keys.mapNotNull { id ->
            installedById[id]?.let { info -> info to EAS_REUSE_PLUGIN_DESCRIPTIONS.getValue(id) }
        }
    }

    DesktopCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "全局会话自动复用",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "已安装的教务与校园扩展会自动共享此处认证状态，无需在各个面板重复登录。",
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
                DesktopBadge(
                    text = if (connected) "已就绪 · ${supportedInstalled.size} 项" else "未登录 · ${supportedInstalled.size} 项",
                    accent = if (connected) palette.successText else palette.textSecondary,
                    backgroundColor = if (connected) palette.successBg else palette.subtleSurface,
                    dotColor = if (connected) palette.successDot else palette.textMuted,
                )
            }

            if (supportedInstalled.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = "当前尚未安装支持全局教务免密复用的扩展，可在「插件中心 → 在线市场」按需安装。",
                        fontSize = 12.5.sp,
                        color = palette.textSecondary,
                    )
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val twoColumn = maxWidth >= 580.dp
                    if (twoColumn) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            supportedInstalled.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEach { (info, desc) ->
                                        PluginReuseTile(
                                            info = info,
                                            description = desc,
                                            connected = connected,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            supportedInstalled.forEach { (info, desc) ->
                                PluginReuseTile(
                                    info = info,
                                    description = desc,
                                    connected = connected,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginReuseTile(
    info: InstalledPluginInfo,
    description: String,
    connected: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    Row(
        modifier = modifier
            .background(palette.subtleSurface, RoundedCornerShape(10.dp))
            .border(1.dp, palette.border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DesktopPluginBadge(
            pluginId = info.record.id,
            label = info.displayName,
            size = 32.dp,
            selected = connected,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = info.displayName,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = description,
                fontSize = 11.5.sp,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DesktopBadge(
            text = if (connected) "已就绪 · 自动免密复用" else "待登录后自动启用",
            accent = if (connected) palette.successText else palette.textSecondary,
            backgroundColor = if (connected) palette.successBg else palette.card,
            dotColor = if (connected) palette.successDot else palette.textMuted,
        )
    }
}

/**
 * 侧边栏手动置顶管理对话框：显式勾选、取消及调整置顶顺序。
 */
@Composable
internal fun ManagePinnedPanelsDialog(
    pluginPanels: List<RegisteredDesktopPanel>,
    pinnedPanelIds: List<String>,
    maxPinned: Int = DesktopConfig.MAX_PINNED_PANEL_IDS,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val panelById = remember(pluginPanels) { pluginPanels.associateBy { it.entry.id } }
    var draftPinned by remember(pluginPanels, pinnedPanelIds, maxPinned) {
        mutableStateOf(
            DesktopConfig.normalizePanelIds(
                pinnedPanelIds.filter { it in panelById },
                maxPinned,
            ),
        )
    }
    val pinnedPanels = remember(draftPinned, panelById) {
        draftPinned.mapNotNull { panelById[it] }
    }
    val pinnedSet = remember(draftPinned) { draftPinned.toSet() }
    val unpinnedPanels = remember(pluginPanels, pinnedSet) {
        pluginPanels.filterNot { it.entry.id in pinnedSet }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "管理侧边栏置顶",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                DesktopBadge(
                    text = "已置顶 ${draftPinned.size} / $maxPinned",
                    accent = if (draftPinned.isNotEmpty()) palette.primary else palette.textSecondary,
                    backgroundColor = if (draftPinned.isNotEmpty()) palette.primarySoft else palette.subtleSurface,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = 460.dp, max = 520.dp)
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "固定常用扩展到侧边栏顶部并自由调整顺序，日常点击切换面板不会再打乱列表。",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "已置顶 (${pinnedPanels.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TabularNumeralStyle,
                        color = palette.textSecondary,
                    )
                    if (pinnedPanels.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = "暂未置顶任何扩展，从下方列表中点击「置顶」即可添加。",
                                fontSize = 12.sp,
                                color = palette.textMuted,
                            )
                        }
                    } else {
                        pinnedPanels.forEachIndexed { idx, panel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.selectedSurface.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.primaryBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DesktopPluginBadge(
                                    pluginId = panel.pluginId,
                                    label = panel.entry.title,
                                    size = 26.dp,
                                    selected = true,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = panel.entry.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = panel.pluginName,
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                DesktopGhostButton(
                                    text = "上移",
                                    enabled = idx > 0,
                                    onClick = {
                                        if (idx > 0) {
                                            val mutable = draftPinned.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx - 1, item)
                                            draftPinned = mutable
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                                DesktopGhostButton(
                                    text = "下移",
                                    enabled = idx < pinnedPanels.lastIndex,
                                    onClick = {
                                        if (idx < pinnedPanels.lastIndex) {
                                            val mutable = draftPinned.toMutableList()
                                            val item = mutable.removeAt(idx)
                                            mutable.add(idx + 1, item)
                                            draftPinned = mutable
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                                DesktopGhostButton(
                                    text = "取消置顶",
                                    color = palette.dangerText,
                                    onClick = {
                                        draftPinned = draftPinned.filterNot { it == panel.entry.id }
                                    },
                                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    if (unpinnedPanels.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "可置顶扩展 (${unpinnedPanels.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TabularNumeralStyle,
                            color = palette.textSecondary,
                        )
                        unpinnedPanels.forEach { panel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.subtleSurface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DesktopPluginBadge(
                                    pluginId = panel.pluginId,
                                    label = panel.entry.title,
                                    size = 26.dp,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = panel.entry.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = panel.pluginName,
                                        fontSize = 11.sp,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                DesktopSecondaryButton(
                                    text = if (draftPinned.size < maxPinned) "置顶" else "已达上限",
                                    enabled = draftPinned.size < maxPinned,
                                    onClick = {
                                        if (draftPinned.size < maxPinned && panel.entry.id !in draftPinned) {
                                            draftPinned = draftPinned + panel.entry.id
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            DesktopGhostButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            DesktopPrimaryButton(
                text = "保存置顶",
                icon = DesktopIcons.Check,
                onClick = { onSave(DesktopConfig.normalizePanelIds(draftPinned, maxPinned)) },
            )
        },
    )
}

@Composable
private fun EndpointChannelSelector(
    selected: HitszEasEndpointMode,
    enabled: Boolean,
    onSelect: (HitszEasEndpointMode) -> Unit,
) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(8.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HitszEasEndpointMode.entries.forEach { mode ->
            val active = mode == selected
            val interaction = remember(mode) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg = when {
                active -> palette.selectedSurface
                hovered && enabled -> palette.hoverSurface
                else -> palette.subtleSurface
            }
            val border = if (active) palette.primaryBorder else palette.border
            val fg = when {
                !enabled -> palette.textMuted
                active -> palette.primary
                else -> palette.textSecondary
            }
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(shape)
                    .background(bg, shape)
                    .border(1.dp, border, shape)
                    .then(
                        if (enabled) {
                            Modifier
                                .hoverable(interaction)
                                .clickable(interactionSource = interaction, indication = null) { onSelect(mode) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = endpointShortLabel(mode),
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun endpointShortLabel(mode: HitszEasEndpointMode): String = when (mode) {
    HitszEasEndpointMode.DIRECT -> "校内直连"
    HitszEasEndpointMode.PROXY -> "校外代理"
}

@Composable
private fun AccountInlineBanner(
    icon: ImageVector,
    text: String,
    accent: Color,
    backgroundColor: Color,
    borderColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor, RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            fontSize = 12.sp,
            color = accent,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DesktopAccountSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    revealed: Boolean,
    onToggleReveal: () -> Unit,
    enabled: Boolean,
    height: Dp = 36.dp,
    onSubmit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = DesktopDesign.palette
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val stroke = when {
        !enabled -> palette.border.copy(alpha = 0.6f)
        focused -> palette.primary
        else -> palette.border
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .background(if (enabled) palette.subtleSurface else palette.subtleSurface.copy(alpha = 0.5f), shape)
                .border(1.dp, stroke, shape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 13.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = if (enabled) palette.textPrimary else palette.textMuted,
                        fontFamily = MaterialTheme.typography.body1.fontFamily,
                    ),
                    cursorBrush = SolidColor(palette.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused },
                )
            }
            Text(
                text = if (revealed) "隐藏" else "显示",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) palette.textSecondary else palette.textMuted,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(enabled = enabled, onClick = onToggleReveal)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun DesktopCheckBoxSquare(checked: Boolean) {
    val palette = DesktopDesign.palette
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .size(15.dp)
            .clip(shape)
            .background(if (checked) palette.primary else palette.card, shape)
            .border(1.dp, if (checked) palette.primary else palette.borderStrong, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = DesktopIcons.Check,
                contentDescription = null,
                tint = palette.onPrimary,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

private fun pickAvatarImageFile(): File? {
    val dialog = FileDialog(null as Frame?, "选择头像图片", FileDialog.LOAD)
    return try {
        dialog.file = AVATAR_IMAGE_EXTENSIONS.joinToString(";") { "*$it" }
        dialog.setFilenameFilter { _, name ->
            AVATAR_IMAGE_EXTENSIONS.any { ext -> name.endsWith(ext, ignoreCase = true) }
        }
        dialog.isVisible = true
        val fileName = dialog.file ?: return null
        File(dialog.directory ?: ".", fileName)
    } finally {
        dialog.dispose()
    }
}

/**
 * 交互式头像手动框选与缩放裁切弹窗：支持拖拽移动取景框、鼠标滚轮与滑块缩放，并实时预览双尺寸圆形效果。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AvatarCropDialog(
    source: LoadedAvatarSource,
    onPickAnother: () -> Unit,
    onConfirm: (AvatarCropSpec) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = DesktopDesign.palette
    val density = LocalDensity.current
    val previewBitmap = remember(source) {
        runCatching { SkiaImage.makeFromEncoded(source.previewBytes).toComposeImageBitmap() }.getOrNull()
    }

    val stageDp = 280.dp
    val stagePx = with(density) { stageDp.toPx() }
    val srcW = source.width.coerceAtLeast(1).toFloat()
    val srcH = source.height.coerceAtLeast(1).toFloat()
    val baseScale = stagePx / minOf(srcW, srcH)

    var zoom by remember(source) { mutableStateOf(1f) }
    var panX by remember(source) { mutableStateOf(0f) }
    var panY by remember(source) { mutableStateOf(0f) }

    fun clampPan(rawX: Float, rawY: Float, targetZoom: Float): Pair<Float, Float> {
        val dispW = srcW * baseScale * targetZoom
        val dispH = srcH * baseScale * targetZoom
        val maxX = ((dispW - stagePx) / 2f).coerceAtLeast(0f)
        val maxY = ((dispH - stagePx) / 2f).coerceAtLeast(0f)
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    fun updateZoom(newZoom: Float) {
        val clampedZoom = newZoom.coerceIn(1f, DesktopAccountStore.MAX_AVATAR_ZOOM)
        val ratio = clampedZoom / zoom
        val (nx, ny) = clampPan(panX * ratio, panY * ratio, clampedZoom)
        zoom = clampedZoom
        panX = nx
        panY = ny
    }

    val currentCrop = remember(zoom, panX, panY, source) {
        val scale = baseScale * zoom
        AvatarCropSpec(
            centerXRatio = ((srcW / 2f - panX / scale) / srcW).coerceIn(0f, 1f),
            centerYRatio = ((srcH / 2f - panY / scale) / srcH).coerceIn(0f, 1f),
            zoom = zoom,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = palette.elevated,
        title = null,
        text = {
            Column(
                modifier = Modifier.widthIn(min = 470.dp, max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "裁切头像",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "拖拽移动取景位置，滚轮或滑块调整缩放范围",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    DesktopBadge(
                        text = "${source.width}×${source.height}",
                        accent = palette.textSecondary,
                        backgroundColor = palette.subtleSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // 左侧正方形拖拽/缩放画布 + 圆形蒙版框
                    Box(
                        modifier = Modifier
                            .size(stageDp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F1216))
                            .border(1.dp, palette.borderStrong, RoundedCornerShape(12.dp))
                            .clipToBounds()
                            .pointerInput(source) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val (nx, ny) = clampPan(panX + dragAmount.x, panY + dragAmount.y, zoom)
                                    panX = nx
                                    panY = ny
                                }
                            }
                            .onPointerEvent(PointerEventType.Scroll) { event ->
                                val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (deltaY != 0f) {
                                    updateZoom(zoom + if (deltaY < 0f) 0.18f else -0.18f)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewBitmap != null) {
                            val dispWDp = with(density) { (srcW * baseScale * zoom).toDp() }
                            val dispHDp = with(density) { (srcH * baseScale * zoom).toDp() }
                            Image(
                                bitmap = previewBitmap,
                                contentDescription = "待裁切头像",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .requiredSize(dispWDp, dispHDp)
                                    .offset { IntOffset(panX.roundToInt(), panY.roundToInt()) },
                            )
                        }
                        // 半透明暗角遮罩 + 清晰圆形框线 + 辅助九宫格线
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val maskPath = Path().apply {
                                fillType = PathFillType.EvenOdd
                                addRect(Rect(0f, 0f, w, h))
                                addOval(Rect(0f, 0f, w, h))
                            }
                            drawPath(maskPath, color = Color.Black.copy(alpha = 0.54f))
                            drawOval(
                                color = Color.White.copy(alpha = 0.90f),
                                topLeft = Offset(1f, 1f),
                                size = androidx.compose.ui.geometry.Size(w - 2f, h - 2f),
                                style = Stroke(width = 1.8.dp.toPx()),
                            )
                            val guideColor = Color.White.copy(alpha = 0.22f)
                            val thirdW = w / 3f
                            val thirdH = h / 3f
                            drawLine(guideColor, Offset(thirdW, 18f), Offset(thirdW, h - 18f), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(thirdW * 2f, 18f), Offset(thirdW * 2f, h - 18f), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(18f, thirdH), Offset(w - 18f, thirdH), strokeWidth = 0.75f)
                            drawLine(guideColor, Offset(18f, thirdH * 2f), Offset(w - 18f, thirdH * 2f), strokeWidth = 0.75f)
                        }
                    }

                    // 右侧实时圆形效果预览
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "实时圆形预览",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularCropPreviewTile(
                                bitmap = previewBitmap,
                                srcW = srcW,
                                srcH = srcH,
                                baseScale = baseScale,
                                stagePx = stagePx,
                                zoom = zoom,
                                panX = panX,
                                panY = panY,
                                size = 76.dp,
                                label = "个人中心 (76px)",
                            )
                            CircularCropPreviewTile(
                                bitmap = previewBitmap,
                                srcW = srcW,
                                srcH = srcH,
                                baseScale = baseScale,
                                stagePx = stagePx,
                                zoom = zoom,
                                panX = panX,
                                panY = panY,
                                size = 32.dp,
                                label = "侧边栏 (32px)",
                            )
                        }
                        DesktopSecondaryButton(
                            text = "重新选图",
                            icon = DesktopIcons.Camera,
                            onClick = onPickAnother,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // 缩放调节条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.subtleSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DesktopGhostButton(
                        text = "－",
                        enabled = zoom > 1.01f,
                        onClick = { updateZoom(zoom - 0.25f) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Slider(
                        value = zoom,
                        onValueChange = { updateZoom(it) },
                        valueRange = 1f..DesktopAccountStore.MAX_AVATAR_ZOOM,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.primary,
                            activeTrackColor = palette.primary,
                            inactiveTrackColor = palette.borderStrong,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    DesktopGhostButton(
                        text = "＋",
                        enabled = zoom < DesktopAccountStore.MAX_AVATAR_ZOOM - 0.01f,
                        onClick = { updateZoom(zoom + 0.25f) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx", zoom),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularNumeralStyle,
                        color = palette.textPrimary,
                        modifier = Modifier.width(34.dp),
                    )
                    DesktopGhostButton(
                        text = "重置",
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        },
        dismissButton = {
            DesktopGhostButton(text = "取消", onClick = onDismiss)
        },
        confirmButton = {
            DesktopPrimaryButton(
                text = "确认裁切并保存",
                icon = DesktopIcons.Check,
                onClick = { onConfirm(currentCrop) },
            )
        },
    )
}

@Composable
private fun CircularCropPreviewTile(
    bitmap: ImageBitmap?,
    srcW: Float,
    srcH: Float,
    baseScale: Float,
    stagePx: Float,
    zoom: Float,
    panX: Float,
    panY: Float,
    size: Dp,
    label: String,
) {
    val palette = DesktopDesign.palette
    val density = LocalDensity.current
    val previewPx = with(density) { size.toPx() }
    val scaleFactor = previewPx / stagePx
    val dispWDp = with(density) { (srcW * baseScale * zoom * scaleFactor).toDp() }
    val dispHDp = with(density) { (srcH * baseScale * zoom * scaleFactor).toDp() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(palette.card, CircleShape)
                .border(1.dp, palette.borderStrong, CircleShape)
                .clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = label,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .requiredSize(dispWDp, dispHDp)
                        .offset {
                            IntOffset(
                                (panX * scaleFactor).roundToInt(),
                                (panY * scaleFactor).roundToInt(),
                            )
                        },
                )
            }
        }
        Text(
            text = label,
            fontSize = 11.sp,
            style = TabularNumeralStyle,
            color = palette.textMuted,
        )
    }
}
