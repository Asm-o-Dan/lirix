package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.lirix.app.analytics.SoundRecord
import com.lirix.app.analytics.SoundRecordKind
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.label
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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

/** Facts of the period that no other block shows; they open the achievements sheet. */
internal data class AchievementFacts(val records: List<SoundRecord>, val tracksWithLyrics: Int, val tracks: Int) {
    companion object {
        fun of(stats: WrappedStats?, sound: SoundSummary?): AchievementFacts? {
            if (stats == null || !stats.hasListening()) return null
            val withLyrics = (stats.uniqueTracksCount * stats.lyricsCoverageRatio).roundToInt().coerceIn(0, stats.uniqueTracksCount)
            return AchievementFacts(sound?.records.orEmpty(), withLyrics, stats.uniqueTracksCount)
        }
    }
}

/** What is closest to completion, the strongest category, saved lyrics and the sound records as a ledger. */
@Composable
private fun AchievementsLedger(groups: Map<String, List<AchievementEntity>>, facts: AchievementFacts?) {
    val digest = remember(groups) { AchievementsDigest.of(groups) }
    digest.closest?.let { next ->
        val title = LirixStrings.message(next.title)
        EditorialLedgerRow(stringResource(R.string.wrapped_achievements_closest),
            stringResource(R.string.wrapped_achievements_progress_value, title, next.currentProgress, next.maxProgress),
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
    if (facts == null) return
    val saved = stringResource(R.string.wrapped_fact_saved_lyrics)
    val share = stringResource(R.string.wrapped_saved_lyrics_share, facts.tracksWithLyrics, facts.tracks)
    EditorialLedgerRow(saved, share, spoken = "$saved: $share", modifier = Modifier.testTag("wrapped-lyrics-coverage"))
    if (facts.records.isEmpty()) return
    EditorialLabel(stringResource(R.string.wrapped_records_title))
    facts.records.forEach { record ->
        val label = record.kind.label()
        val figure = if (record.kind == SoundRecordKind.FASTEST) stringResource(R.string.wrapped_sound_tempo_value, record.value)
        else stringResource(R.string.wrapped_percent, record.value)
        EditorialLedgerRow(label, "${record.title} · $figure", spoken = "$label: ${record.title}, $figure", maxValueLines = 2)
    }
}

/**
 * The full catalogue in an editorial sheet: the ledger of what is close and what the period broke,
 * then every achievement by category with its status, description and progress, and the note that
 * sound achievements need track data.
 */
@Composable
internal fun WrappedAchievementsSheet(
    groups: Map<String, List<AchievementEntity>>,
    unlocked: Int,
    total: Int,
    metadataEnabled: Boolean,
    onDismiss: () -> Unit,
    facts: AchievementFacts? = null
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
        AchievementsLedger(groups, facts)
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
