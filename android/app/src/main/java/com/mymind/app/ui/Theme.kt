package com.mymind.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymind.app.R
import com.mymind.app.core.SyncStatus

object MyMindColors {
    val Background = Color(0xFF18191C)
    val SurfaceCard = Color(0xFF1E1F22)
    val SurfaceElevated = Color(0xFF23252A)
    val SurfaceHigher = Color(0xFF2B2E35)
    val PrimaryText = Color(0xFFECEEF2)
    val SecondaryText = Color(0xFF9EA4B0)
    val MutedText = Color(0xFF6F7684)
    val Accent = Color(0xFF7393E8)
    val OnAccent = Color(0xFF111318)
    val Success = Color(0xFF52B788)
    val Warning = Color(0xFFE0A458)
    val Danger = Color(0xFFE06C75)
    val BorderSubtle = Color(0x14FFFFFF)
    val BorderStrong = Color(0x26FFFFFF)
}

val LoraFontFamily: FontFamily = FontFamily(
    Font(R.font.lora_regular, FontWeight.Normal)
)

private val MyMindDarkColorScheme = darkColorScheme(
    primary = MyMindColors.Accent,
    onPrimary = MyMindColors.OnAccent,
    primaryContainer = MyMindColors.SurfaceElevated,
    onPrimaryContainer = MyMindColors.PrimaryText,
    secondary = MyMindColors.SecondaryText,
    onSecondary = MyMindColors.Background,
    secondaryContainer = MyMindColors.SurfaceElevated,
    onSecondaryContainer = MyMindColors.PrimaryText,
    tertiary = MyMindColors.Success,
    onTertiary = MyMindColors.OnAccent,
    background = MyMindColors.Background,
    onBackground = MyMindColors.PrimaryText,
    surface = MyMindColors.SurfaceCard,
    onSurface = MyMindColors.PrimaryText,
    surfaceVariant = MyMindColors.SurfaceElevated,
    onSurfaceVariant = MyMindColors.SecondaryText,
    surfaceContainerLowest = MyMindColors.Background,
    surfaceContainerLow = MyMindColors.SurfaceCard,
    surfaceContainer = MyMindColors.SurfaceElevated,
    surfaceContainerHigh = MyMindColors.SurfaceHigher,
    surfaceContainerHighest = Color(0xFF32363E),
    outline = MyMindColors.BorderStrong,
    outlineVariant = MyMindColors.BorderSubtle,
    error = MyMindColors.Danger,
    onError = Color.White,
    errorContainer = Color(0x33E06C75),
    onErrorContainer = MyMindColors.PrimaryText
)

private val MyMindTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        color = MyMindColors.PrimaryText
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = MyMindColors.PrimaryText
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = MyMindColors.PrimaryText
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = MyMindColors.PrimaryText
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = MyMindColors.PrimaryText
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = MyMindColors.SecondaryText
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        color = MyMindColors.PrimaryText
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = MyMindColors.SecondaryText
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        color = MyMindColors.SecondaryText
    )
)

@Composable
fun MyMindTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MyMindDarkColorScheme,
        typography = MyMindTypography,
        content = content
    )
}

@Composable
fun SyncStatusPill(
    status: SyncStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = when (status) {
        SyncStatus.NotConfigured -> "Local only"
        is SyncStatus.Idle -> "Synced"
        SyncStatus.Syncing -> "Syncing…"
        SyncStatus.OfflineSavedLocally -> "Offline — saved locally"
        is SyncStatus.Error -> "Sync error"
    }

    val textColor = when (status) {
        is SyncStatus.Error -> MyMindColors.Danger
        SyncStatus.OfflineSavedLocally -> MyMindColors.Warning
        is SyncStatus.Idle -> MyMindColors.PrimaryText
        SyncStatus.Syncing, SyncStatus.NotConfigured -> MyMindColors.SecondaryText
    }

    val backgroundColor = when (status) {
        is SyncStatus.Error -> MyMindColors.Danger.copy(alpha = 0.12f)
        SyncStatus.OfflineSavedLocally -> MyMindColors.Warning.copy(alpha = 0.12f)
        else -> MyMindColors.SurfaceCard
    }

    val borderColor = when (status) {
        is SyncStatus.Error -> MyMindColors.Danger.copy(alpha = 0.35f)
        SyncStatus.OfflineSavedLocally -> MyMindColors.Warning.copy(alpha = 0.32f)
        else -> MyMindColors.BorderSubtle
    }

    val dotColor = when (status) {
        is SyncStatus.Idle -> MyMindColors.Success
        SyncStatus.OfflineSavedLocally -> MyMindColors.Warning
        is SyncStatus.Error -> MyMindColors.Danger
        SyncStatus.NotConfigured -> MyMindColors.MutedText
        SyncStatus.Syncing -> MyMindColors.Accent
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = status !is SyncStatus.Syncing, onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (status is SyncStatus.Syncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    strokeWidth = 1.5.dp,
                    color = MyMindColors.Accent
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(color = dotColor, shape = CircleShape)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
