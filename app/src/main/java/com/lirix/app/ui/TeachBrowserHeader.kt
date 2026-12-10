package com.lirix.app.ui

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Top bar, overflow menu, outdated-rule banner, and collapsible address bar for [TeachModeScreen].
 */
@Composable
internal fun TeachBrowserHeader(
    boundTrack: TrackEntity?,
    onClose: () -> Unit,
    showMenu: Boolean,
    onShowMenuChange: (Boolean) -> Unit,
    isInspectorMode: Boolean,
    onToggleInspector: () -> Unit,
    canGoBack: Boolean,
    onGoBack: () -> Unit,
    onReload: () -> Unit,
    onResetSelection: () -> Unit,
    onOpenImport: () -> Unit,
    onExportRule: () -> Unit,
    onOpenInBrowser: () -> Unit,
    isRuleOutdated: Boolean,
    onDismissOutdatedBanner: () -> Unit,
    isAddressBarExpanded: Boolean,
    onAddressBarExpandedChange: (Boolean) -> Unit,
    detectedDomain: String,
    currentUrl: String,
    addressInput: String,
    onAddressInputChange: (String) -> Unit,
    onNavigateToAddress: (String) -> Unit
) {
    val tokens = LirixThemeTokens.colors
    val onAccent = tokens.appBackground

    // 1. Header: Close, title, menu
    Surface(
        color = tokens.surfaceCard,
        border = BorderStroke(1.dp, tokens.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.teach_close), tint = tokens.textPrimary)
            }

            Text(
                text = if (boundTrack != null) {
                    stringResource(R.string.teach_title_track, boundTrack.title, boundTrack.artist)
                } else {
                    stringResource(R.string.teach_title_generic)
                },
                style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )

            Box {
                IconButton(onClick = { onShowMenuChange(true) }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.teach_menu), tint = tokens.textPrimary)
                }

                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { onShowMenuChange(false) },
                    modifier = Modifier.background(tokens.surfaceElevated)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(if (isInspectorMode) R.string.teach_menu_surfing else R.string.teach_menu_inspector),
                                color = tokens.textPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isInspectorMode) Icons.Default.Language else Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = tokens.accentPrimary
                            )
                        },
                        onClick = {
                            onShowMenuChange(false)
                            onToggleInspector()
                        }
                    )

                    if (canGoBack) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.teach_menu_back), color = tokens.textPrimary) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = tokens.accentPrimary) },
                            onClick = {
                                onShowMenuChange(false)
                                onGoBack()
                            }
                        )
                    }

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.teach_menu_reset), color = tokens.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, tint = tokens.textSecondary) },
                        onClick = {
                            onShowMenuChange(false)
                            onResetSelection()
                        }
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.teach_menu_import), color = tokens.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null, tint = tokens.accentPrimary) },
                        onClick = {
                            onShowMenuChange(false)
                            onOpenImport()
                        }
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.teach_menu_export), color = tokens.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = tokens.accentPrimary) },
                        onClick = {
                            onShowMenuChange(false)
                            onExportRule()
                        }
                    )

                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.teach_menu_open_browser), color = tokens.textPrimary) },
                        leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = tokens.textSecondary) },
                        onClick = {
                            onShowMenuChange(false)
                            onOpenInBrowser()
                        }
                    )
                }
            }
        }
    }

    // Outdated rule banner: only on content sites, never on search engines.
    if (isRuleOutdated) {
        Surface(
            color = tokens.surfaceElevated,
            border = BorderStroke(1.dp, tokens.accentPrimary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = tokens.accentPrimary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.teach_outdated_banner),
                    style = LirixMobileTypography.bodySmall,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismissOutdatedBanner) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.teach_hide_hint), tint = tokens.textSecondary)
                }
            }
        }
    }

    // Collapsible address bar (R4)
    Surface(
        color = tokens.surfaceElevated,
        border = BorderStroke(1.dp, tokens.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        AnimatedVisibility(visible = !isAddressBarExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canGoBack) {
                    IconButton(onClick = onGoBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.teach_nav_back), tint = tokens.textPrimary)
                    }
                }
                IconButton(onClick = onReload) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.teach_nav_reload), tint = tokens.textSecondary)
                }

                val displayDomain = detectedDomain.ifBlank {
                    runCatching { Uri.parse(currentUrl).host.orEmpty() }.getOrDefault("")
                }.removePrefix("www.")
                val expandLabel = stringResource(R.string.teach_address_expand)
                Surface(
                    onClick = { onAddressBarExpandedChange(true) },
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.surfaceCard,
                    border = BorderStroke(1.dp, tokens.borderSubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = tokens.accentPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = displayDomain.ifBlank { stringResource(R.string.teach_address_placeholder) },
                            style = LirixMobileTypography.bodySmall,
                            color = if (displayDomain.isNotBlank()) tokens.textPrimary else tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = expandLabel, tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    onClick = onToggleInspector,
                    shape = RoundedCornerShape(16.dp),
                    color = if (isInspectorMode) tokens.accentPrimary else tokens.surfaceCard,
                    border = BorderStroke(1.dp, if (isInspectorMode) tokens.accentPrimary else tokens.borderSubtle)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (isInspectorMode) Icons.Default.TouchApp else Icons.Default.Language,
                            contentDescription = null,
                            tint = if (isInspectorMode) onAccent else tokens.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(if (isInspectorMode) R.string.teach_mode_select else R.string.teach_mode_surf),
                            style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (isInspectorMode) onAccent else tokens.textPrimary
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = isAddressBarExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = addressInput,
                    onValueChange = onAddressInputChange,
                    placeholder = {
                        Text(stringResource(R.string.teach_address_input_hint), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary)
                    },
                    textStyle = LirixMobileTypography.bodySmall.copy(color = tokens.textPrimary),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.accentPrimary,
                        unfocusedBorderColor = tokens.borderSubtle
                    ),
                    modifier = Modifier.weight(1f)
                )

                val clipboard = LocalClipboardManager.current
                IconButton(onClick = {
                    clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let(onAddressInputChange)
                }) {
                    Icon(Icons.Default.ContentPaste, contentDescription = stringResource(R.string.teach_paste), tint = tokens.accentPrimary)
                }

                IconButton(onClick = { onNavigateToAddress(addressInput) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.teach_go), tint = tokens.accentPrimary)
                }

                IconButton(onClick = { onAddressBarExpandedChange(false) }) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.teach_collapse), tint = tokens.textSecondary)
                }
            }
        }
    }
}
