package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.achievementCategoryLabel
import com.lirix.app.ui.achievementCategoryOrder
import com.lirix.app.ui.components.EditorialLabel
import com.lirix.app.ui.components.EditorialLedgerRow
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.editorialAccent
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens

/** Achievements grouped by kind (unknown kinds count as special); inside a group completed ones first, then the closest to completion. */
internal fun achievementGroups(achievements: List<AchievementEntity>): Map<String, List<AchievementEntity>> =
    achievements.groupBy { if (it.category in achievementCategoryOrder) it.category else "SPECIAL" }
        .mapValues { (_, list) ->
            list.sortedWith(compareByDescending<AchievementEntity> { it.isUnlocked }
                .thenByDescending { it.currentProgress.toFloat() / it.maxProgress.coerceAtLeast(1) }.thenBy { it.id })
        }

/** Pure teaser of the achievements summary: what is closest to completion and the strongest category. */
internal data class AchievementsDigest(val closest: AchievementEntity?, val bestCategory: Pair<String, List<AchievementEntity>>?) {
    companion object {
        fun of(groups: Map<String, List<AchievementEntity>>): AchievementsDigest {
            val all = groups.values.flatten()
            // Only progress that is really under way: a counted goal with at least one step made.
            val closest = all.filter { !it.isUnlocked && it.maxProgress > 1 && it.currentProgress > 0 }
                .sortedWith(compareByDescending<AchievementEntity> { it.currentProgress.toFloat() / it.maxProgress }.thenBy { it.id })
                .firstOrNull()
            val best = achievementCategoryOrder.mapNotNull { category -> groups[category]?.let { category to it } }
                .filter { (_, list) -> list.any { it.isUnlocked } }
                .maxWithOrNull(compareBy<Pair<String, List<AchievementEntity>>> { (_, list) -> list.count { it.isUnlocked }.toFloat() / list.size }
                    .thenByDescending { (category, _) -> achievementCategoryOrder.indexOf(category) })
            return AchievementsDigest(closest, best)
        }
    }
}

/**
 * Compact achievements summary of «Итоги»: kicker, the unlocked share as a tabular figure over a
 * hairline, what is closest to completion and the strongest category, and a ≥ 48 dp way into the
 * full catalogue ([WrappedAchievementsSheet]).
 */
@Composable
internal fun WrappedAchievementsCard(
    groups: Map<String, List<AchievementEntity>>,
    unlocked: Int,
    total: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius)
    val accent = WrappedPalette.displayAccent(colors)
    val fraction = if (total > 0) (unlocked.toFloat() / total).coerceIn(0f, 1f) else 0f
    val digest = AchievementsDigest.of(groups)
    Column(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp).testTag("wrapped-achievements")
    ) {
        WrappedKicker(stringResource(R.string.wrapped_achievements_kicker))
        Spacer(Modifier.height(10.dp))
        val spoken = stringResource(R.string.wrapped_achievements_spoken, unlocked, total)
        // The tag goes before the clearing semantics: anything after it on the node is cleared too.
        Column(Modifier.fillMaxWidth().testTag("wrapped-achievements-figure").clearAndSetSemantics { contentDescription = spoken }) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$unlocked", style = WrappedType.numeral(48.sp), color = accent, maxLines = 1)
                Text(" / $total", style = WrappedType.numeral(24.sp), color = colors.textPrimary, maxLines = 1,
                    modifier = Modifier.padding(bottom = 6.dp))
            }
            Text(stringResource(R.string.wrapped_achievements_unlocked_label).uppercase(), style = WrappedType.micro, color = colors.textPrimary)
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(3.dp).background(colors.textPrimary.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent))
        }
        if (digest.closest != null || digest.bestCategory != null) Spacer(Modifier.height(10.dp))
        digest.closest?.let { next ->
            val title = LirixStrings.message(next.title)
            val value = stringResource(R.string.wrapped_achievements_progress_value, title, next.currentProgress, next.maxProgress)
            EditorialLedgerRow(stringResource(R.string.wrapped_achievements_closest), value,
                spoken = "${stringResource(R.string.wrapped_achievements_closest)}: $title, " +
                    stringResource(R.string.wrapped_achievement_progress_cd, next.currentProgress, next.maxProgress),
                maxValueLines = 2, modifier = Modifier.testTag("wrapped-achievements-closest"))
        }
        digest.bestCategory?.let { (category, list) ->
            val label = achievementCategoryLabel(category)
            val done = list.count { it.isUnlocked }
            EditorialLedgerRow(stringResource(R.string.wrapped_achievements_best_category),
                stringResource(R.string.wrapped_achievements_progress_value, label, done, list.size),
                spoken = "${stringResource(R.string.wrapped_achievements_best_category)}: $label, " +
                    stringResource(R.string.wrapped_achievement_progress_cd, done, list.size),
                maxValueLines = 2, modifier = Modifier.testTag("wrapped-achievements-best"))
        }
        Spacer(Modifier.height(10.dp))
        HairlineRule(color = colors.borderSubtle)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onOpen)
                .testTag("wrapped-achievements-open"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.wrapped_achievements_open), style = EditorialType.label, color = colors.textPrimary,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * The full catalogue in an editorial sheet: every achievement by category with its status,
 * description and progress, and the note that sound achievements need track data.
 */
@Composable
internal fun WrappedAchievementsSheet(
    groups: Map<String, List<AchievementEntity>>,
    unlocked: Int,
    total: Int,
    metadataEnabled: Boolean,
    onDismiss: () -> Unit
) {
    val colors = LirixThemeTokens.colors
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.wrapped_achievements_kicker),
        title = stringResource(R.string.wrapped_achievements_sheet_title, unlocked, total),
        modifier = Modifier.testTag("wrapped-achievements-sheet"),
        actions = {
            EditorialPrimaryButton(stringResource(R.string.action_close), onClick = onDismiss, modifier = Modifier.testTag("wrapped-achievements-close"))
        }
    ) {
        if (!metadataEnabled && groups.containsKey("SOUND")) {
            val rule = editorialAccent(colors)
            Text(stringResource(R.string.achievement_sound_needs_data), style = EditorialType.caption, color = colors.textSecondary,
                modifier = Modifier.padding(top = 14.dp).fillMaxWidth()
                    .drawBehind { drawRect(rule, Offset.Zero, Size(2.dp.toPx(), size.height)) }
                    .padding(start = 12.dp).testTag("wrapped-achievements-sound-hint"))
        }
        for (category in achievementCategoryOrder) {
            val group = groups[category] ?: continue
            EditorialLabel(stringResource(R.string.achievement_group_title, achievementCategoryLabel(category),
                group.count { it.isUnlocked }, group.size))
            group.forEachIndexed { index, achievement ->
                if (index > 0) HairlineRule(color = colors.borderSubtle.copy(alpha = 0.6f))
                WrappedAchievementRow(achievement)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** One achievement: status mark, title, description and, until it is completed, progress. Read as one phrase. */
@Composable
internal fun WrappedAchievementRow(achievement: AchievementEntity, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val unlocked = achievement.isUnlocked
    val accent = editorialAccent(colors)
    val counted = !unlocked && achievement.maxProgress > 1
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).semantics(mergeDescendants = true) {}
            .padding(vertical = 10.dp).testTag("achievement-${achievement.id}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.padding(top = 1.dp).size(26.dp).clip(CircleShape)
                .then(if (unlocked) Modifier.background(accent) else Modifier.border(1.dp, colors.textPrimary.copy(alpha = 0.28f), CircleShape)),
            contentAlignment = Alignment.Center
        ) {
            if (unlocked) Icon(Icons.Default.Check, stringResource(R.string.wrapped_achievement_unlocked_cd),
                tint = WrappedPalette.onColor(accent), modifier = Modifier.size(16.dp))
            else Icon(Icons.Default.Lock, stringResource(R.string.wrapped_achievement_locked_cd),
                tint = colors.textSecondary, modifier = Modifier.size(13.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                LirixStrings.message(achievement.title),
                style = EditorialType.bodyStrong.copy(fontSize = 15.sp, lineHeight = 19.sp,
                    fontWeight = if (unlocked) FontWeight.SemiBold else FontWeight.Medium),
                color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(LirixStrings.message(achievement.description), style = EditorialType.caption, color = colors.textSecondary,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (counted) {
                val fraction = (achievement.currentProgress.toFloat() / achievement.maxProgress).coerceIn(0f, 1f)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(2.dp).background(colors.textPrimary.copy(alpha = 0.12f))) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("${achievement.currentProgress} / ${achievement.maxProgress}", style = EditorialType.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary, maxLines = 1)
                }
            }
        }
    }
}
