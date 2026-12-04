package com.stupidtree.hitax.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * First-run value proposition for OH-MY-HITA.
 * Caller supplies system-bar padding; this screen consumes none.
 */
@Composable
fun OnboardingIntroScreen(
    onContinue: () -> Unit,
    onStartOver: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val layoutSpec = OnboardingIntroLayoutSpec.forViewport(
            availableWidthDp = maxWidth.value,
            availableHeightDp = maxHeight.value,
            fontScale = fontScale,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = layoutSpec.horizontalPaddingDp.dp,
                    end = layoutSpec.horizontalPaddingDp.dp,
                    top = layoutSpec.topPaddingDp.dp,
                    bottom = layoutSpec.bottomPaddingDp.dp,
                ),
        ) {
            BrandRow()
            Spacer(Modifier.height(layoutSpec.afterBrandSpacerDp.dp))
            HeroGraphic(layoutSpec)
            Spacer(Modifier.height(layoutSpec.afterHeroSpacerDp.dp))
            Text(
                text = OnboardingIntroContent.HEADLINE,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                softWrap = true,
                maxLines = layoutSpec.maxCopyLines,
                overflow = TextOverflow.Visible,
            )
            Spacer(Modifier.height(layoutSpec.afterHeadlineSpacerDp.dp))
            Text(
                text = OnboardingIntroContent.LEAD_BODY,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
                maxLines = layoutSpec.maxCopyLines,
                overflow = TextOverflow.Visible,
            )
            Spacer(Modifier.height(layoutSpec.afterLeadSpacerDp.dp))
            OnboardingIntroContent.FEATURES.forEachIndexed { index, feature ->
                if (index > 0) {
                    Spacer(Modifier.height(layoutSpec.featureGapDp.dp))
                }
                FeatureRow(
                    icon = featureIcon(feature.id),
                    title = feature.title,
                    body = feature.body,
                    maxLines = layoutSpec.maxCopyLines,
                )
            }
            Spacer(Modifier.height(layoutSpec.beforeActionsSpacerDp.dp))
            Button(
                onClick = onContinue,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = layoutSpec.primaryButtonMinHeightDp.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = OnboardingIntroContent.PRIMARY_CTA,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    softWrap = true,
                    maxLines = layoutSpec.maxCopyLines,
                    overflow = TextOverflow.Visible,
                )
            }
            Spacer(Modifier.height(layoutSpec.betweenActionsSpacerDp.dp))
            OutlinedButton(
                onClick = onStartOver,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = layoutSpec.secondaryButtonMinHeightDp.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text(
                    text = OnboardingIntroContent.SECONDARY_CTA,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    softWrap = true,
                    maxLines = layoutSpec.maxCopyLines,
                    overflow = TextOverflow.Visible,
                )
            }
            Spacer(Modifier.height(layoutSpec.beforeFooterSpacerDp.dp))
            Text(
                text = OnboardingIntroContent.FOOTER_HINT,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = layoutSpec.maxCopyLines,
                overflow = TextOverflow.Visible,
            )
        }
    }
}

private fun featureIcon(featureId: String): ImageVector = when (featureId) {
    "microkernel" -> Icons.Rounded.Memory
    "composable" -> Icons.Rounded.Tune
    else -> Icons.Rounded.SwapHoriz
}

@Composable
private fun BrandRow() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 30.dp, minHeight = 30.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = OnboardingIntroContent.BRAND_MONOGRAM,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Text(
            text = OnboardingIntroContent.BRAND_NAME,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            softWrap = true,
            maxLines = 2,
            overflow = TextOverflow.Visible,
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Text(
                text = OnboardingIntroContent.STEP_BADGE,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = 2,
                overflow = TextOverflow.Visible,
            )
        }
    }
}

@Composable
private fun HeroGraphic(layoutSpec: OnboardingIntroLayoutSpec) {
    val tileOffsetScale = if (layoutSpec.compact) 0.72f else 0.85f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = layoutSpec.heroHeightDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(layoutSpec.heroGlowSizeDp.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), CircleShape),
        )
        PluginTile(
            Icons.Rounded.AccessTime,
            layoutSpec.heroTileSizeDp,
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (18f * tileOffsetScale).dp, y = (16f * tileOffsetScale).dp),
        )
        PluginTile(
            Icons.AutoMirrored.Rounded.Article,
            layoutSpec.heroTileSizeDp,
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-16f * tileOffsetScale).dp, y = (4f * tileOffsetScale).dp),
        )
        PluginTile(
            Icons.Rounded.Insights,
            layoutSpec.heroTileSizeDp,
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = (8f * tileOffsetScale).dp, y = (-14f * tileOffsetScale).dp),
        )
        PluginTile(
            Icons.Rounded.Extension,
            layoutSpec.heroTileSizeDp,
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-12f * tileOffsetScale).dp, y = (-12f * tileOffsetScale).dp),
        )
        Surface(
            modifier = Modifier.sizeIn(
                minWidth = layoutSpec.heroCoreMinSizeDp.dp,
                minHeight = layoutSpec.heroCoreMinSizeDp.dp,
            ),
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shadowElevation = 10.dp,
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = null,
                        modifier = Modifier.size(if (layoutSpec.compact) 28.dp else 32.dp),
                    )
                    Text(
                        text = OnboardingIntroContent.HERO_CORE_LABEL,
                        modifier = Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        softWrap = true,
                        maxLines = 2,
                        overflow = TextOverflow.Visible,
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginTile(icon: ImageVector, tileSizeDp: Int, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(tileSizeDp.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size((tileSizeDp / 2).dp))
        }
    }
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    title: String,
    body: String,
    maxLines: Int = Int.MAX_VALUE,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(21.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                softWrap = true,
                maxLines = maxLines,
                overflow = TextOverflow.Visible,
            )
            Text(
                text = body,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 3.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
                maxLines = maxLines,
                overflow = TextOverflow.Visible,
            )
        }
    }
}

@Preview(name = "Standard Phone", showBackground = true, widthDp = 390, heightDp = 780)
@Preview(name = "Compact Narrow Phone", showBackground = true, widthDp = 320, heightDp = 640)
@Preview(name = "Large Font 1.5x", showBackground = true, widthDp = 360, heightDp = 720, fontScale = 1.5f)
@Preview(name = "Extra Large Font 2.0x", showBackground = true, widthDp = 360, heightDp = 720, fontScale = 2.0f)
@Composable
private fun OnboardingIntroScreenPreview() {
    MaterialTheme {
        Surface {
            OnboardingIntroScreen(onContinue = {}, onStartOver = {})
        }
    }
}
