package com.alicia.cloudstorage.phone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.R
import com.alicia.cloudstorage.phone.data.AppTab

@Composable
internal fun AliciaFloatingAdd(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .offset(x = (-9).dp, y = (-76).dp)
            .then(modifier)
            .shadow(6.dp, CircleShape, ambientColor = PrimaryBlue.copy(alpha = 0.24f), spotColor = PrimaryBlue.copy(alpha = 0.32f))
            .clip(CircleShape)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ReferenceIcon(ReferenceAsset.PlusBlue, "新增", Modifier.fillMaxSize().scale(1.04f))
    }
}

@Composable
internal fun AliciaBottomBar(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
    onOpenAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val leftItems = listOf(
        AppTab.HOME to ("首页" to AliciaGlyph.Home),
        AppTab.FILES to ("文件" to AliciaGlyph.Folder),
    )
    val rightItems = listOf(
        AppTab.TRANSFERS to ("传输" to AliciaGlyph.Download),
        AppTab.ME to ("我的" to AliciaGlyph.Person),
    )
    val shape = remember { AiCradleNavigationShape() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.035f),
                spotColor = Color.Black.copy(alpha = 0.055f),
            )
            .border(0.6.dp, Color(0xFFE1E6EF), shape),
        color = Color.White,
        shape = shape,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(106.dp),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leftItems.forEach { (tab, pair) ->
                    AliciaNavItem(
                        label = pair.first,
                        glyph = pair.second,
                        selected = selectedTab == tab,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                rightItems.forEach { (tab, pair) ->
                    AliciaNavItem(
                        label = pair.first,
                        glyph = pair.second,
                        selected = selectedTab == tab,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            AliciaAiNavItem(
                onClick = onOpenAi,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

private class AiCradleNavigationShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val baseTop = with(density) { 38.dp.toPx() }
        val topCorner = with(density) { 24.dp.toPx() }
        val shoulder = with(density) { 58.dp.toPx() }
        val center = size.width / 2f
        val path = Path().apply {
            moveTo(0f, baseTop + topCorner)
            quadraticBezierTo(0f, baseTop, topCorner, baseTop)
            lineTo(center - shoulder, baseTop)
            cubicTo(
                center - shoulder * 0.72f,
                baseTop,
                center - shoulder * 0.64f,
                0f,
                center,
                0f,
            )
            cubicTo(
                center + shoulder * 0.64f,
                0f,
                center + shoulder * 0.72f,
                baseTop,
                center + shoulder,
                baseTop,
            )
            lineTo(size.width - topCorner, baseTop)
            quadraticBezierTo(size.width, baseTop, size.width, baseTop + topCorner)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
private fun AliciaAiNavItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 70 else 110),
        label = "ai-nav-press",
    )

    Column(
        modifier = modifier
            .width(82.dp)
            .padding(top = 8.dp)
            .scale(pressScale)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_ai_nav_entry),
            contentDescription = "AI助手",
            modifier = Modifier.size(62.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Image(
            painter = painterResource(R.drawable.ai_assistant_wordmark),
            contentDescription = null,
            modifier = Modifier
                .width(64.dp)
                .height(23.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun AliciaNavItem(
    label: String,
    glyph: AliciaGlyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) PrimaryBlueDeep else Color(0xFF121826)
    val referenceAsset = navReferenceAsset(glyph) ?: ReferenceAsset.FolderBlack
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ReferenceIcon(
            asset = referenceAsset,
            contentDescription = label,
            modifier = Modifier.size(22.dp),
            tint = tint,
        )
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}
