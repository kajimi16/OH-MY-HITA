package com.stupidtree.hita.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.host.InstalledPluginInfo
import org.jetbrains.skia.Image as SkiaImage
import javax.swing.SwingUtilities

internal enum class AccountLoginMethod(val label: String) {
    CREDENTIALS("学号密码直连"),
    WEB_POPUP("一键弹窗登录"),
    MANUAL_COOKIE("手动 Cookie"),
}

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
@Composable
internal fun DesktopAccountView(
    controller: DesktopAccountController,
    installedPlugins: List<InstalledPluginInfo>,
    modifier: Modifier = Modifier,
) {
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

            CrossPluginReuseCard(
                installedPlugins = installedPlugins,
                connected = connected,
            )

            Spacer(Modifier.height(4.dp))
        }
    }
}
