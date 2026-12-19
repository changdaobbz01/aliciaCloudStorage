package com.alicia.cloudstorage.phone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AiChatPresentation(paddingValues: PaddingValues, content: @Composable (Modifier) -> Unit) {
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
    ) {
        val geometry = homeAssistantGeometry(maxWidth, aiChatOpen = true)
        HomeAssistantArtwork(
            aiChatOpen = true,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(y = geometry.artworkOffsetY)
                .fillMaxWidth(),
        )
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(horizontal = pageInset)) {
                HomeHeroHeader(height = geometry.headerHeight)
            }
            content(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
internal fun HeaderIconButton(
    asset: ReferenceAsset,
    contentDescription: String,
    onClick: () -> Unit,
    diameter: Dp = 44.dp,
    enabled: Boolean = true,
) {
    var spinRequest by remember(asset) { mutableIntStateOf(0) }
    val rotation = remember(asset) { Animatable(0f) }

    LaunchedEffect(asset, spinRequest) {
        if (asset != ReferenceAsset.RefreshBlack || spinRequest == 0) {
            return@LaunchedEffect
        }
        rotation.snapTo(0f)
        rotation.animateTo(
            targetValue = 360f,
            animationSpec = tween(durationMillis = 650, easing = LinearEasing),
        )
        rotation.snapTo(0f)
    }

    Box(
        modifier = Modifier
            .size(diameter)
            .clip(RoundedCornerShape(14.dp))
            .noRippleClickable(enabled = enabled) {
                if (asset == ReferenceAsset.RefreshBlack) {
                    spinRequest += 1
                }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (asset == ReferenceAsset.RefreshBlack) {
            ReferenceIcon(
                asset = ReferenceAsset.RefreshBlack,
                contentDescription = contentDescription,
                tint = PrimaryBlue,
                modifier = Modifier
                    .size(21.dp)
                    .rotate(rotation.value),
            )
        } else if (asset == ReferenceAsset.ShareLinksBlue) {
            ReferenceIcon(asset, contentDescription, Modifier.size(28.dp))
        } else {
            ReferenceIcon(
                asset = asset,
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(32.dp)
                    .scale(1.6f),
            )
        }
    }
}

@Composable
internal fun SelectionCircle(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    SelectionIndicator(
        selected = selected,
        modifier = modifier.noRippleClickable(onClick = onClick),
        size = size,
    )
}

@Composable
internal fun SelectionIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    val borderColor = Color(0xFFCBD1DC)
    val fillColor = Color.White.copy(alpha = 0.68f)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            ReferenceIcon(
                asset = ReferenceAsset.CheckBlueCircle,
                contentDescription = "已选择",
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.9f),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size - 3.dp)
                    .clip(CircleShape)
                    .background(fillColor)
                    .border(1.5.dp, borderColor, CircleShape),
            )
        }
    }
}

@Composable
internal fun UnderlineTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(48.dp)
            .fillMaxHeight()
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(label, color = if (selected) PrimaryBlueDeep else Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) PrimaryBlueDeep else Color.Transparent),
        )
    }
}

private val GroupedCardCorner = 18.dp

internal fun groupedCardShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) GroupedCardCorner else 0.dp,
    topEnd = if (first) GroupedCardCorner else 0.dp,
    bottomStart = if (last) GroupedCardCorner else 0.dp,
    bottomEnd = if (last) GroupedCardCorner else 0.dp,
)

internal fun Modifier.groupedCardOutline(first: Boolean, last: Boolean): Modifier = drawWithContent {
    drawContent()
    val strokeWidth = 1.dp.toPx()
    val inset = strokeWidth / 2
    val radius = GroupedCardCorner.toPx()
    // Extend the outline past shared row boundaries so only the outer card edges are drawn.
    val top = if (first) inset else -radius
    val bottom = if (last) size.height - inset else size.height + radius
    clipRect {
        drawRoundRect(
            color = SoftLine,
            topLeft = Offset(inset, top),
            size = Size(size.width - strokeWidth, bottom - top),
            cornerRadius = CornerRadius(radius - inset),
            style = Stroke(strokeWidth),
        )
    }
}

@Composable
internal fun Avatar(
    url: String?,
    fallback: String,
    size: androidx.compose.ui.unit.Dp,
    onClick: (() -> Unit)? = null,
) {
    UserAvatar(
        url = url,
        fallback = fallback,
        size = size,
        onClick = onClick,
    )
}

@Composable
internal fun LoadingCard(message: String) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = PrimaryBlue)
            Text(message, color = Muted)
        }
    }
}

@Composable
internal fun ErrorCard(
    message: String,
    onRetry: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7F2)),
        shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFB38F)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, color = Danger, fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(14.dp)) {
                Text("重试")
            }
        }
    }
}

@Composable
internal fun EmptyCard(message: String) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReferenceIcon(ReferenceAsset.FolderSolidBlue, contentDescription = null, modifier = Modifier.size(38.dp))
            Text(message, color = Muted, fontWeight = FontWeight.SemiBold)
        }
    }
}
