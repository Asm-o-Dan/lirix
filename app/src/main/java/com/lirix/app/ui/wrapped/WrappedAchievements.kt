package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily

/** Achievements headline with the completed share as a bar. */
@Composable
internal fun WrappedAchievementsHeader(unlocked: Int, total: Int, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val fraction = if (total > 0) (unlocked.toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.wrapped_achievements_title, unlocked, total),
            style = LirixMobileTypography.titleLarge.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary, modifier = Modifier.semantics { heading() }
        )
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.surfaceElevated)) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentSecondary))))
        }
    }
}

/** One achievement: status badge, title, description and progress until it is completed. */
@Composable
internal fun WrappedAchievementRow(achievement: AchievementEntity, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val unlocked = achievement.isUnlocked
    val shape = RoundedCornerShape(colors.cardCornerRadius)
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clip(shape)
            .background(if (unlocked) colors.accentPrimary.copy(alpha = 0.08f) else colors.surfaceCard)
            .border(1.dp, if (unlocked) colors.accentPrimary.copy(alpha = 0.35f) else colors.borderSubtle, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("achievement-${achievement.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(
                if (unlocked) Brush.linearGradient(listOf(colors.accentPrimary, colors.accentSecondary))
                else Brush.linearGradient(listOf(colors.surfaceElevated, colors.surfaceElevated))
            ),
            contentAlignment = Alignment.Center
        ) {
            if (unlocked) Icon(Icons.Default.Check, stringResource(R.string.wrapped_achievement_unlocked_cd), tint = colors.onAccent(), modifier = Modifier.size(18.dp))
            else Icon(Icons.Default.Lock, stringResource(R.string.wrapped_achievement_locked_cd), tint = colors.textSecondary, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    LirixStrings.message(achievement.title),
                    style = LirixMobileTypography.titleSmall.copy(fontWeight = if (unlocked) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (unlocked) colors.textPrimary else colors.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                if (!unlocked && achievement.maxProgress > 1) {
                    Text("${achievement.currentProgress} / ${achievement.maxProgress}", style = LirixMobileTypography.labelSmall, color = colors.textSecondary)
                }
            }
            Text(LirixStrings.message(achievement.description), style = LirixMobileTypography.bodySmall, color = colors.textMuted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!unlocked && achievement.maxProgress > 1) {
                val fraction = (achievement.currentProgress.toFloat() / achievement.maxProgress).coerceIn(0f, 1f)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(colors.surfaceElevated)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(colors.accentPrimary))
                }
            }
        }
    }
}
