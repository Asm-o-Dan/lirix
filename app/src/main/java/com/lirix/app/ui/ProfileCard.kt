package com.lirix.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.analytics.ListeningProfileEngine
import com.lirix.app.analytics.ProfileAvatar
import com.lirix.app.analytics.ProfileAvatarGenerator
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.ui.components.EditorialHairline
import com.lirix.app.ui.components.EditorialLabel
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.ProfileAvatarView
import com.lirix.app.ui.components.editorialAccent
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The avatar the user chose. Stored locally and included in the Android backup; never generated silently. */
class ProfileAvatarStore(private val preferences: SharedPreferences) {
    private val _avatar = MutableStateFlow(ProfileAvatar.decode(preferences.getString(KEY, null)) ?: ProfileAvatar.Neutral)
    val avatar: StateFlow<ProfileAvatar> = _avatar

    fun save(value: ProfileAvatar) {
        preferences.edit().putString(KEY, value.encode()).apply()
        _avatar.value = value
    }

    companion object {
        const val PREFS_NAME = "lirix_profile"
        private const val KEY = "avatar"
        @Volatile private var instance: ProfileAvatarStore? = null
        fun of(context: Context): ProfileAvatarStore = instance ?: synchronized(this) {
            instance ?: ProfileAvatarStore(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}

/**
 * The local profile on «Итоги»: the avatar the user chose as a ≥ 48 dp header button that opens
 * the avatar editor. Genres and counts are not repeated here; the banner and «Звучание» show them.
 * [metadata] only feeds the deterministic "build from my listening" suggestion of the editor.
 */
@Composable
fun ProfileAvatarButton(tracks: List<TrackEntity>, metadata: List<TrackMetadataEntity>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember(context.applicationContext) { ProfileAvatarStore.of(context) }
    val avatar by store.avatar.collectAsState()
    var editing by rememberSaveable { mutableStateOf(false) }
    val changeLabel = stringResource(R.string.profile_avatar_change)
    Box(
        modifier.size(48.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = changeLabel) { editing = true }
            .semantics { contentDescription = changeLabel }.testTag("profile-avatar"),
        contentAlignment = Alignment.Center
    ) {
        ProfileAvatarView(avatar, 40.dp)
    }
    if (editing) {
        val suggestion = remember(tracks, metadata) { ProfileAvatarGenerator.fromListening(ListeningProfileEngine.build(tracks, metadata).avatarInput) }
        ProfileAvatarDialog(initial = avatar, suggestion = suggestion,
            onSave = { store.save(it); editing = false }, onDismiss = { editing = false })
    }
}

/** The avatar editor as an editorial sheet: a live preview, one row of options per layer and the deterministic suggestion. */
@Composable
internal fun ProfileAvatarDialog(initial: ProfileAvatar, suggestion: ProfileAvatar, onSave: (ProfileAvatar) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<ProfileAvatar, String>(
        save = { it.encode() }, restore = { ProfileAvatar.decode(it) })) { mutableStateOf(initial) }
    val colors = LirixThemeTokens.colors

    @Composable
    fun Layer(titleRes: Int, count: Int, selected: Int, tag: String, variant: (Int) -> ProfileAvatar) {
        EditorialLabel(stringResource(titleRes))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(count) { index ->
                val chosen = index == selected
                val description = stringResource(R.string.profile_avatar_option, stringResource(titleRes), index + 1, count)
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                    .border(BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) editorialAccent(colors) else colors.borderSubtle), RoundedCornerShape(12.dp))
                    .selectable(selected = chosen, role = Role.RadioButton) { draft = variant(index) }
                    .semantics { contentDescription = description }.testTag("avatar-$tag-$index"),
                    contentAlignment = Alignment.Center) {
                    ProfileAvatarView(variant(index), 36.dp)
                }
            }
        }
    }

    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.profile_title),
        title = stringResource(R.string.profile_avatar_title),
        modifier = Modifier.testTag("profile-avatar-sheet"),
        actions = {
            EditorialTextButton(stringResource(R.string.dialog_cancel), onClick = onDismiss)
            EditorialPrimaryButton(stringResource(R.string.action_done), onClick = { onSave(draft) }, modifier = Modifier.testTag("avatar-done"))
        }
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 2.dp), contentAlignment = Alignment.Center) { ProfileAvatarView(draft, 88.dp) }
        Layer(R.string.profile_avatar_palette, ProfileAvatar.PALETTES, draft.palette, "palette") { draft.copy(palette = it) }
        Layer(R.string.profile_avatar_shape, ProfileAvatar.SHAPES, draft.shape, "shape") { draft.copy(shape = it) }
        Layer(R.string.profile_avatar_pattern, ProfileAvatar.PATTERNS, draft.pattern, "pattern") { draft.copy(pattern = it) }
        Layer(R.string.profile_avatar_accent, ProfileAvatar.ACCENTS, draft.accent, "accent") { draft.copy(accent = it) }
        Spacer(Modifier.height(18.dp))
        EditorialHairline(color = colors.borderSubtle)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { draft = suggestion }.testTag("avatar-from-stats"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.profile_avatar_from_stats), style = EditorialType.label, color = colors.textPrimary, modifier = Modifier.weight(1f))
            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = editorialAccent(colors), modifier = Modifier.size(18.dp))
        }
        Text(stringResource(R.string.profile_avatar_from_stats_hint), style = EditorialType.caption, color = colors.textSecondary,
            modifier = Modifier.padding(bottom = 16.dp))
    }
}
