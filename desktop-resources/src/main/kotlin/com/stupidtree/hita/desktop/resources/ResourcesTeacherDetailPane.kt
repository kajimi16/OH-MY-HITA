package com.stupidtree.hita.desktop.resources

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginBadge
import com.stupidtree.hita.desktop.uikit.PluginBadgeTone
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginEmptyState
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.pluginUiTokens
import com.stupidtree.hita.desktop.uikit.tnumTextStyle

@Composable
internal fun TeacherProfileDetailPane(
    detail: TeacherDetail?,
    controller: ResourcesController,
    scrollable: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val t = pluginUiTokens()
    if (detail == null) {
        PluginEmptyState(
            title = "选择教师查看完整主页",
            description = "点击左侧任意教师即可载入完整主页信息",
            modifier = modifier,
        )
        return
    }

    val scrollModifier = if (scrollable) {
        Modifier.verticalScroll(rememberScrollState())
    } else {
        Modifier
    }

    SelectionContainer(modifier = modifier) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(t.card, RoundedCornerShape(12.dp))
                .border(1.dp, t.border, RoundedCornerShape(12.dp))
                .then(scrollModifier)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TeacherHeroCard(detail = detail, controller = controller)
            TeacherSectionsReader(detail = detail, controller = controller)
        }
    }
}

@Composable
private fun TeacherHeroCard(
    detail: TeacherDetail,
    controller: ResourcesController,
) {
    val t = pluginUiTokens()
    val avatarBitmap: ImageBitmap? = remember(detail.summary.id, detail.avatarBytes) {
        detail.avatarBytes?.let { bytes ->
            runCatching {
                org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
            }.getOrNull()
        }
    }
    val contactsToDisplay = remember(detail.structuredContacts, detail.contacts) {
        if (detail.structuredContacts.isNotEmpty()) {
            detail.structuredContacts
        } else {
            detail.contacts.map { raw ->
                val idx = raw.indexOfFirst { it == '：' || it == ':' }
                if (idx in 1 until raw.length - 1) {
                    TeacherContact(raw.substring(0, idx).trim(), raw.substring(idx + 1).trim())
                } else {
                    TeacherContact("联系", raw)
                }
            }
        }
    }
    val profileUrl = detail.homepageUrl?.takeIf { it.isNotBlank() }
        ?: detail.summary.profileUrl(ResourcesClient.TEACHER_BASE_URL)
    val heroShape = RoundedCornerShape(10.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(heroShape)
            .background(t.subtleSurface, heroShape)
            .border(1.dp, t.border, heroShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (avatarBitmap != null) {
                Image(
                    bitmap = avatarBitmap,
                    contentDescription = detail.summary.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, t.borderStrong, RoundedCornerShape(12.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.primarySoft, RoundedCornerShape(12.dp))
                        .border(1.dp, t.primaryBorder, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = detail.summary.name.take(1),
                        color = t.primary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = detail.summary.name,
                            color = t.textPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        detail.post?.let { PluginBadge(text = it, tone = PluginBadgeTone.INFO) }
                        detail.honor?.let { PluginBadge(text = it, tone = PluginBadgeTone.SUCCESS) }
                        detail.country?.let { PluginBadge(text = it, tone = PluginBadgeTone.NEUTRAL) }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PluginButton(
                            text = "复制主页",
                            onClick = { controller.copyText(profileUrl, "${detail.summary.name} 主页链接") },
                            variant = PluginButtonVariant.OUTLINE,
                        )
                        PluginButton(
                            text = "浏览器打开",
                            onClick = { controller.openTeacherProfile(detail.summary) },
                            variant = PluginButtonVariant.PRIMARY,
                        )
                    }
                }

                val metaParts = listOfNotNull(
                    (detail.position ?: detail.summary.department)?.takeIf { it.isNotBlank() }?.let { "所在单位：$it" },
                    detail.discipline?.takeIf { it.isNotBlank() }?.let { "学科：$it" },
                    detail.modifyDate?.takeIf { it.isNotBlank() }?.let { "更新：$it" },
                    detail.visitCount?.let { "人气：$it" },
                )
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString("  ·  "),
                        style = tnumTextStyle(fontSize = 12.5.sp, lineHeight = 18.sp, color = t.textSecondary),
                    )
                }

                val interests = detail.label
                    ?.split(',', '，', '、', ';', '；')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                if (interests.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("研究方向", color = t.textMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        interests.forEach { tag ->
                            PluginBadge(text = tag, tone = PluginBadgeTone.NEUTRAL)
                        }
                    }
                }
            }
        }

        detail.describe?.takeIf { it.isNotBlank() }?.let { desc ->
            Text(
                text = desc,
                color = t.textPrimary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        }

        if (contactsToDisplay.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                contactsToDisplay.forEach { c ->
                    val chipShape = RoundedCornerShape(8.dp)
                    Row(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(t.card, chipShape)
                            .border(1.dp, t.border, chipShape)
                            .clickable { controller.copyText(c.value, "${detail.summary.name} ${c.label}") }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = c.label,
                            color = t.primary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = c.value,
                            style = tnumTextStyle(fontSize = 12.sp, color = t.textPrimary),
                        )
                        Text(
                            text = "复制",
                            color = t.textMuted,
                            fontSize = 10.5.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TeacherSectionsReader(
    detail: TeacherDetail,
    controller: ResourcesController,
) {
    val t = pluginUiTokens()
    if (detail.sections.isEmpty()) {
        PluginEmptyState(
            title = "暂无更多公开分栏",
            description = "该教师未在官网公开更多正文分栏，或正文格式暂未收录。",
            actionLabel = "在浏览器打开完整主页",
            onAction = { controller.openTeacherProfile(detail.summary) },
        )
        return
    }

    val hasZh = detail.sections.any { it.language == "zh" }
    val hasEn = detail.sections.any { it.language == "en" }
    var langFilter by remember(detail.summary.id) { mutableStateOf(if (hasZh) "zh" else "en") }
    var showAll by remember(detail.summary.id) { mutableStateOf(false) }

    val filteredSections = remember(detail.sections, langFilter, hasZh, hasEn) {
        if (hasZh && hasEn) {
            detail.sections.filter { it.language == langFilter }.ifEmpty { detail.sections }
        } else {
            detail.sections
        }
    }

    var selectedTabIndex by remember(detail.summary.id, langFilter) { mutableStateOf(0) }
    val safeIndex = selectedTabIndex.coerceIn(0, (filteredSections.size - 1).coerceAtLeast(0))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                filteredSections.forEachIndexed { idx, sec ->
                    val active = !showAll && idx == safeIndex
                    PluginFilterChip(
                        text = sec.title,
                        selected = active,
                        onClick = {
                            showAll = false
                            selectedTabIndex = idx
                        },
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasZh && hasEn) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(t.subtleSurface, CircleShape)
                            .border(1.dp, t.border, CircleShape)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        listOf("zh" to "中文", "en" to "EN").forEach { (code, label) ->
                            val active = langFilter == code
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (active) t.card else Color.Transparent, CircleShape)
                                    .clickable { langFilter = code }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) t.primary else t.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                PluginFilterChip(
                    text = if (showAll) "分页查看" else "展开全部 (${filteredSections.size})",
                    selected = showAll,
                    onClick = { showAll = !showAll },
                )
            }
        }

        val visibleSections = if (showAll) filteredSections else listOf(filteredSections[safeIndex])
        visibleSections.forEach { section ->
            if (showAll) {
                Text(
                    text = section.title,
                    color = t.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            val blocks = section.subSections.ifEmpty {
                listOf(TeacherSubSection(title = section.title, content = section.content))
            }
            blocks.forEach { block ->
                TeacherSubSectionCard(block = block)
            }
        }
    }
}

@Composable
private fun TeacherSubSectionCard(block: TeacherSubSection) {
    val t = pluginUiTokens()
    val cardShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(t.subtleSurface, cardShape)
            .border(1.dp, t.border, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(CircleShape)
                    .background(t.primary),
            )
            Text(
                text = block.title,
                color = t.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = block.content,
            color = t.textPrimary.copy(alpha = 0.9f),
            fontSize = 13.sp,
            lineHeight = 21.sp,
        )
    }
}
