package com.stupidtree.hita.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private val AVATAR_IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".bmp", ".gif")

@Composable
internal fun ProfileHeroCard(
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

internal fun pickAvatarImageFile(): File? {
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
