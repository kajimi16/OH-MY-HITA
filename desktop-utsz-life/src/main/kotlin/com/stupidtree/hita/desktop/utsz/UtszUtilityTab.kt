package com.stupidtree.hita.desktop.utsz

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stupidtree.hita.desktop.uikit.PluginButton
import com.stupidtree.hita.desktop.uikit.PluginButtonVariant
import com.stupidtree.hita.desktop.uikit.PluginFilterChip
import com.stupidtree.hita.desktop.uikit.PluginSectionCard
import com.stupidtree.hita.desktop.uikit.PluginTextField
import com.stupidtree.hita.desktop.uikit.TnumTextStyle
import com.stupidtree.hita.desktop.uikit.pluginUiTokens

@Composable
internal fun UtilityTabSection(
    uiState: UtszUiState,
    controller: UtszLifeController,
    onOpenAuthTab: () -> Unit,
) {
    val t = pluginUiTokens()
    val pref = uiState.roomPref
    PluginSectionCard(
        title = "宿舍水电费实时查询",
        subtitle = "支持荔园 6-10 栋、研究生公寓电/水、国际设计学院与国际校区",
        trailing = {
            if (!uiState.synjonesConnected) {
                PluginButton(
                    text = "先配置一卡通令牌",
                    onClick = onOpenAuthTab,
                    variant = PluginButtonVariant.OUTLINE,
                )
            }
            PluginButton(
                text = "查询实时余额",
                onClick = { controller.queryUtilityBalance() },
                variant = PluginButtonVariant.PRIMARY,
                enabled = uiState.synjonesConnected && !uiState.busy && pref.room.isNotBlank(),
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UtszUtilityFeeItem.entries.forEach { item ->
                PluginFilterChip(
                    text = item.shortArea,
                    selected = pref.feeitemid == item.feeItemId,
                    onClick = { controller.selectUtilityFeeItem(item.feeItemId) },
                    enabled = !uiState.busy,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("快速选房：", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.textSecondary)
            PluginButton(
                text = "读取楼栋",
                onClick = { controller.loadUtilityCascade(level = 0) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
            PluginButton(
                text = "读取楼层",
                onClick = { controller.loadUtilityCascade(level = 1) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
            PluginButton(
                text = "读取房间",
                onClick = { controller.loadUtilityCascade(level = 2) },
                variant = PluginButtonVariant.OUTLINE,
                enabled = uiState.synjonesConnected && !uiState.busy,
                height = 28.dp,
            )
        }

        if (uiState.level0Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择楼栋 / 校区：",
                options = uiState.level0Options,
                selectedValue = pref.campus.ifBlank { pref.building },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(campus = opt.value, campusName = opt.name, building = opt.value, buildingName = opt.name)
                    }
                },
            )
        }
        if (uiState.level1Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择楼栋 / 楼层：",
                options = uiState.level1Options,
                selectedValue = pref.building.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(building = opt.value, buildingName = opt.name)
                    }
                },
            )
        }
        if (uiState.level2Options.isNotEmpty()) {
            CascadeOptionRow(
                label = "选择房间：",
                options = uiState.level2Options,
                selectedValue = pref.room.ifBlank { pref.floor },
                onSelect = { opt ->
                    controller.updateAndSaveRoomPreference {
                        it.copy(room = opt.value, roomName = opt.name)
                    }
                },
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PluginTextField(
                value = pref.campus,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(campus = v) } },
                label = "校区（可选）",
                placeholder = "校区代码",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.building,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(building = v) } },
                label = "楼栋",
                placeholder = "楼栋编号",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.floor,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(floor = v) } },
                label = "楼层",
                placeholder = "楼层",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
            PluginTextField(
                value = pref.room,
                onValueChange = { v -> controller.updateAndSaveRoomPreference { it.copy(room = v) } },
                label = "房间号",
                placeholder = "房间编号",
                modifier = Modifier.weight(1f),
                height = 36.dp,
            )
        }

        uiState.utilityBalance?.let { bal ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.subtleSurface, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${bal.feeItemName} · ${bal.roomName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = t.textPrimary,
                        )
                        if (bal.updateDateTime.isNotBlank()) {
                            Text(
                                text = "更新于 ${bal.updateDateTime}",
                                fontSize = 11.sp,
                                style = TnumTextStyle,
                                color = t.textMuted,
                            )
                        }
                    }
                    Text(
                        text = "￥${bal.surplusCharge}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        style = TnumTextStyle,
                        color = t.successText,
                    )
                }
                val detailParts = listOfNotNull(
                    bal.prepaidBalanceYuan?.let { "预付费 ￥$it" },
                    bal.subsidyTotalYuan?.let { "补助合计 ￥$it" },
                    bal.totalElecKwh?.let { "总用电 $it kWh" },
                    bal.totalWaterTon?.let { "总用水 $it 吨" },
                    bal.allocationElecKwh?.let { "分摊电 $it kWh" },
                    bal.allocationWaterTon?.let { "分摊水 $it 吨" },
                ).joinToString(" · ")
                if (detailParts.isNotBlank()) {
                    Text(detailParts, fontSize = 12.sp, style = TnumTextStyle, color = t.textSecondary)
                }
                if (bal.showData.isNotEmpty()) {
                    Divider(color = t.border)
                    bal.showData.forEach { (k, v) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(k, fontSize = 12.sp, color = t.textMuted)
                            Text(v, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = TnumTextStyle, color = t.textPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CascadeOptionRow(
    label: String,
    options: List<UtszCascadeOption>,
    selectedValue: String,
    onSelect: (UtszCascadeOption) -> Unit,
) {
    val t = pluginUiTokens()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 12.sp, color = t.textSecondary)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                PluginFilterChip(
                    text = opt.name,
                    selected = opt.value == selectedValue,
                    onClick = { onSelect(opt) },
                )
            }
        }
    }
}
