/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.delay

/**
 * Resolves the localized display title for a [WorkoutDetailTabConfig] (`REQ-UI-408.1`).
 */
@Composable
fun resolveWorkoutDetailTabTitle(tab: WorkoutDetailTabConfig): String {
    return if (tab.customTitle.isNotBlank()) {
        tab.customTitle
    } else {
        stringResource(tab.preset.defaultTitleRes)
    }
}

private const val RENAME_PERSIST_DEBOUNCE_MS = 250L
private const val MAX_IN_FLIGHT_SNAPSHOTS = 32
private const val SAVER_INDEX_TABS = 0
private const val SAVER_INDEX_SELECTED = 1
private const val SAVER_INDEX_DRAFT = 2
private const val SAVER_INDEX_PENDING = 3
private const val SAVER_INDEX_RESET_EPOCH = 4

/**
 * Deterministic semantics test tags for [WorkoutDetailTabsConfigSheet] (`REQ-UI-408.5`, `ATT-9713`).
 */
object WorkoutDetailTabsConfigTestTags {
    const val RENAME_FIELD = "tabs_config_rename_field"
    const val RESET_DEFAULTS_BUTTON = "tabs_config_reset_defaults"
    fun tabPill(tabId: String): String = "tabs_config_pill_$tabId"
}

/**
 * Resolves the initial tab index to focus inside [WorkoutDetailTabsConfigSheet] from the active
 * Workout Details tab ID (`REQ-UI-408.5`, `ATT-9713`), falling back safely to index `0`.
 */
internal fun resolveInitialSelectedTabIndex(
    tabs: List<WorkoutDetailTabConfig>,
    initialSelectedTabId: String?
): Int {
    if (tabs.isEmpty() || initialSelectedTabId.isNullOrBlank()) return 0
    val match = tabs.indexOfFirst { it.id == initialSelectedTabId }
    return if (match >= 0) match else 0
}

/**
 * Local optimistic session state for [WorkoutDetailTabsConfigSheet] (`REQ-UI-408.5`, `ATT-9981`).
 *
 * Keeps synchronous local state for tab renames and structural edits decoupled from asynchronous
 * DataStore round-trip emissions so delayed or out-of-order emissions never overwrite active
 * typing, cursor position, or IME composition, while explicit resets and idle external updates
 * synchronize cleanly.
 */
@Stable
internal class WorkoutDetailTabsDraftState(
    initialTabs: List<WorkoutDetailTabConfig>,
    initialSelectedTabId: String?,
    onPersistTabs: (List<WorkoutDetailTabConfig>) -> Unit,
    onResetDefaults: () -> Unit
) {
    private var persistCallback: (List<WorkoutDetailTabConfig>) -> Unit = onPersistTabs
    private var resetCallback: () -> Unit = onResetDefaults
    private var lastObservedExternalTabs: List<WorkoutDetailTabConfig> =
        WorkoutDetailTabConfig.validateConfigs(initialTabs)
    private var lastDispatchedSnapshot: List<WorkoutDetailTabConfig> = lastObservedExternalTabs
    private val inFlightSnapshots = ArrayDeque<List<WorkoutDetailTabConfig>>()
    private val supersededSnapshots = ArrayDeque<List<WorkoutDetailTabConfig>>()

    var localTabs: List<WorkoutDetailTabConfig> by mutableStateOf(lastObservedExternalTabs)
        private set

    var selectedTabIndex: Int by mutableIntStateOf(
        resolveInitialSelectedTabIndex(lastObservedExternalTabs, initialSelectedTabId)
    )
        private set

    val safeSelectedIndex: Int
        get() = selectedTabIndex.coerceIn(0, (localTabs.size - 1).coerceAtLeast(0))

    val currentTab: WorkoutDetailTabConfig
        get() = localTabs[safeSelectedIndex]

    var renameDraft: String by mutableStateOf(currentTab.customTitle)
        private set

    var hasPendingRename: Boolean by mutableStateOf(false)
        private set

    var resetEpoch: Int by mutableIntStateOf(0)
        private set

    fun updateCallbacks(
        onPersistTabs: (List<WorkoutDetailTabConfig>) -> Unit,
        onResetDefaults: () -> Unit
    ) {
        persistCallback = onPersistTabs
        resetCallback = onResetDefaults
    }

    fun onExternalTabsChanged(incomingRawTabs: List<WorkoutDetailTabConfig>) {
        val incoming = WorkoutDetailTabConfig.validateConfigs(incomingRawTabs)
        if (incoming == lastObservedExternalTabs) {
            return
        }
        lastObservedExternalTabs = incoming

        val matchedIndex = inFlightSnapshots.indexOfLast { it == incoming }
        if (matchedIndex >= 0) {
            repeat(matchedIndex + 1) { inFlightSnapshots.removeFirst() }
        } else if (supersededSnapshots.remove(incoming)) {
            // Delayed or out-of-order echo of a previously superseded local edit: ignore.
        } else if (!hasPendingRename && inFlightSnapshots.isEmpty()) {
            applyExternalTabs(incoming)
        }
    }

    fun onRenameInput(rawInput: String) {
        val sanitized = rawInput.replace('\n', ' ').replace('\r', ' ')
        if (sanitized == renameDraft) {
            return
        }
        renameDraft = sanitized
        localTabs = WorkoutDetailTabConfig.renameTab(localTabs, safeSelectedIndex, sanitized)
        hasPendingRename = true
    }

    fun commitAndPersistRename(trimDraftUi: Boolean) {
        val normalizedTabs = normalizeTitlesForPersist(localTabs)
        if (trimDraftUi) {
            localTabs = normalizedTabs
            renameDraft = currentTab.customTitle
        }
        hasPendingRename = false
        if (normalizedTabs != lastDispatchedSnapshot) {
            dispatchTabsChange(normalizedTabs)
        }
    }

    fun commitRenameIfPending() {
        if (hasPendingRename) {
            commitAndPersistRename(trimDraftUi = true)
        }
    }

    fun onSelectTab(index: Int) {
        val targetIndex = index.coerceIn(0, (localTabs.size - 1).coerceAtLeast(0))
        if (targetIndex == safeSelectedIndex) {
            return
        }
        commitAndPersistRename(trimDraftUi = true)
        selectedTabIndex = targetIndex
        renameDraft = currentTab.customTitle
    }

    fun onAddCustomTab() {
        applyStructuralMutation { base, _ ->
            val updated = WorkoutDetailTabConfig.addCustomTab(base)
            updated to updated.lastIndex
        }
    }

    fun onMoveSelectedTab(targetIndex: Int) {
        applyStructuralMutation { base, currentIdx ->
            val updated = WorkoutDetailTabConfig.moveTab(base, currentIdx, targetIndex)
            updated to targetIndex
        }
    }

    fun onDeleteSelectedTab() {
        applyStructuralMutation { base, currentIdx ->
            val updated = WorkoutDetailTabConfig.deleteTab(base, currentIdx)
            updated to currentIdx.coerceAtMost(updated.lastIndex)
        }
    }

    fun onToggleSection(section: WorkoutDetailSectionType) {
        applyStructuralMutation { base, currentIdx ->
            WorkoutDetailTabConfig.toggleSectionInTab(base, currentIdx, section) to currentIdx
        }
    }

    fun onMoveSection(fromIndex: Int, toIndex: Int) {
        applyStructuralMutation { base, currentIdx ->
            WorkoutDetailTabConfig.moveSectionInTab(base, currentIdx, fromIndex, toIndex) to currentIdx
        }
    }

    fun onResetDefaultsClick() {
        hasPendingRename = false
        inFlightSnapshots.forEach { recordSuperseded(it) }
        recordSuperseded(lastDispatchedSnapshot)
        inFlightSnapshots.clear()
        val defaults = WorkoutDetailTabConfig.validateConfigs(WorkoutDetailTabConfig.DEFAULT_TABS)
        supersededSnapshots.remove(defaults)
        localTabs = defaults
        selectedTabIndex = 0
        renameDraft = currentTab.customTitle
        lastDispatchedSnapshot = defaults
        inFlightSnapshots.addLast(defaults)
        resetEpoch += 1
        resetCallback()
    }

    private fun applyExternalTabs(incoming: List<WorkoutDetailTabConfig>) {
        val activeTabId = currentTab.id
        val preservedIndex = incoming.indexOfFirst { it.id == activeTabId }
        localTabs = incoming
        selectedTabIndex = if (preservedIndex >= 0) {
            preservedIndex
        } else {
            safeSelectedIndex.coerceIn(0, (incoming.size - 1).coerceAtLeast(0))
        }
        renameDraft = currentTab.customTitle
        lastDispatchedSnapshot = incoming
        resetEpoch += 1
    }

    private fun applyStructuralMutation(
        transform: (List<WorkoutDetailTabConfig>, Int) -> Pair<List<WorkoutDetailTabConfig>, Int>
    ) {
        val base = normalizeTitlesForPersist(localTabs)
        hasPendingRename = false
        val (mutated, nextIndex) = transform(base, safeSelectedIndex)
        val validated = WorkoutDetailTabConfig.validateConfigs(mutated)
        localTabs = validated
        selectedTabIndex = nextIndex.coerceIn(0, (validated.size - 1).coerceAtLeast(0))
        renameDraft = currentTab.customTitle
        if (validated != lastDispatchedSnapshot) {
            dispatchTabsChange(validated)
        }
    }

    private fun dispatchTabsChange(validated: List<WorkoutDetailTabConfig>) {
        if (lastDispatchedSnapshot != validated) {
            recordSuperseded(lastDispatchedSnapshot)
        }
        supersededSnapshots.remove(validated)
        lastDispatchedSnapshot = validated
        if (inFlightSnapshots.size >= MAX_IN_FLIGHT_SNAPSHOTS) {
            inFlightSnapshots.removeFirst()
        }
        inFlightSnapshots.addLast(validated)
        persistCallback(validated)
    }

    private fun recordSuperseded(snapshot: List<WorkoutDetailTabConfig>) {
        if (supersededSnapshots.size >= MAX_IN_FLIGHT_SNAPSHOTS) {
            supersededSnapshots.removeFirst()
        }
        supersededSnapshots.addLast(snapshot)
    }

    private fun restoreFromSaved(
        savedTabs: List<WorkoutDetailTabConfig>,
        savedIndex: Int,
        savedDraft: String,
        savedPending: Boolean,
        savedResetEpoch: Int
    ) {
        localTabs = WorkoutDetailTabConfig.validateConfigs(savedTabs)
        selectedTabIndex = savedIndex.coerceIn(0, (localTabs.size - 1).coerceAtLeast(0))
        renameDraft = savedDraft
        hasPendingRename = savedPending
        resetEpoch = savedResetEpoch
    }

    companion object {
        internal fun normalizeTitlesForPersist(
            tabs: List<WorkoutDetailTabConfig>
        ): List<WorkoutDetailTabConfig> =
            WorkoutDetailTabConfig.validateConfigs(
                tabs.map { tab ->
                    val trimmed = tab.customTitle.trim()
                    if (trimmed == tab.customTitle) tab else tab.copy(customTitle = trimmed)
                }
            )

        internal fun saver(
            externalTabs: List<WorkoutDetailTabConfig>,
            onPersistTabs: (List<WorkoutDetailTabConfig>) -> Unit,
            onResetDefaults: () -> Unit
        ): Saver<WorkoutDetailTabsDraftState, Any> = listSaver(
            save = { state ->
                listOf(
                    WorkoutDetailTabConfig.serializeTabs(state.localTabs),
                    state.safeSelectedIndex,
                    state.renameDraft,
                    state.hasPendingRename,
                    state.resetEpoch
                )
            },
            restore = { saved ->
                val restoredTabs = WorkoutDetailTabConfig.deserializeTabs(
                    saved[SAVER_INDEX_TABS] as String
                )
                WorkoutDetailTabsDraftState(
                    initialTabs = externalTabs,
                    initialSelectedTabId = null,
                    onPersistTabs = onPersistTabs,
                    onResetDefaults = onResetDefaults
                ).apply {
                    restoreFromSaved(
                        savedTabs = restoredTabs,
                        savedIndex = saved[SAVER_INDEX_SELECTED] as Int,
                        savedDraft = saved[SAVER_INDEX_DRAFT] as String,
                        savedPending = saved[SAVER_INDEX_PENDING] as Boolean,
                        savedResetEpoch = saved[SAVER_INDEX_RESET_EPOCH] as Int
                    )
                }
            }
        )
    }
}

private val TAB_ACTION_SPACING = 8.dp
private val TAB_ACTION_BUTTON_SIZE = 36.dp
private const val DISABLED_ICON_ALPHA = 0.38f

@Composable
private fun TabRenameAndActionsRow(
    tabId: String,
    resetEpoch: Int,
    renameDraft: String,
    defaultTitle: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onRenameInput: (String) -> Unit,
    onCommitRename: () -> Unit,
    onCommitRenameIfPending: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TAB_ACTION_SPACING)
    ) {
        key(tabId, resetEpoch) {
            var hadFocus by remember { mutableStateOf(false) }
            OutlinedTextField(
                value = renameDraft,
                onValueChange = onRenameInput,
                label = { Text(stringResource(R.string.workout_detail_tabs_rename_tab)) },
                placeholder = { Text(defaultTitle) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        onCommitRename()
                        focusManager.clearFocus()
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focusState ->
                        if (hadFocus && !focusState.isFocused) {
                            onCommitRenameIfPending()
                        }
                        hadFocus = focusState.isFocused
                    }
                    .testTag(WorkoutDetailTabsConfigTestTags.RENAME_FIELD)
            )
        }

        TabReorderAndDeleteActions(
            canMoveUp = canMoveUp,
            canMoveDown = canMoveDown,
            canDelete = canDelete,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onDelete = onDelete
        )
    }
}

@Composable
private fun TabReorderAndDeleteActions(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    IconButton(
        onClick = onMoveUp,
        enabled = canMoveUp,
        modifier = Modifier.size(TAB_ACTION_BUTTON_SIZE)
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowUp,
            contentDescription = stringResource(R.string.action_move_up)
        )
    }

    IconButton(
        onClick = onMoveDown,
        enabled = canMoveDown,
        modifier = Modifier.size(TAB_ACTION_BUTTON_SIZE)
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.action_move_down)
        )
    }

    IconButton(
        onClick = onDelete,
        enabled = canDelete,
        modifier = Modifier.size(TAB_ACTION_BUTTON_SIZE)
    ) {
        Icon(
            imageVector = Icons.Default.Delete,
            contentDescription = stringResource(R.string.workout_detail_tabs_delete_tab),
            tint = if (canDelete) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ICON_ALPHA)
            }
        )
    }
}

/**
 * Interactive modal bottom sheet for configuring Workout Detail tabs (`REQ-UI-408.5` / `ATT-3920`, `ATT-9713`).
 *
 * Supports:
 * - Opening pre-focused on the currently active Workout Details tab ([initialSelectedTabId])
 * - Adding custom tabs (`addCustomTab`)
 * - Renaming tabs (`renameTab`)
 * - Reordering tabs (`moveTab`)
 * - Deleting tabs (`deleteTab`, minimum 1 tab enforced)
 * - Toggling and reordering the 17 [WorkoutDetailSectionType] sections per tab (`toggleSectionInTab`, `moveSectionInTab`),
 *   keeping [WorkoutDetailSectionType.MAP] pinned at index `0` whenever enabled
 * - Resetting to the canonical default tabs ([WorkoutDetailTabConfig.DEFAULT_TABS])
 *
 * Note: Hosted inside [AppModalBottomSheet] which provides its own outer vertical scroll (`scrollable = true`),
 * avoiding nested `verticalScroll` containers (Rule 23 Section 5.8).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkoutDetailTabsConfigSheet(
    tabs: List<WorkoutDetailTabConfig>,
    onTabsChange: (List<WorkoutDetailTabConfig>) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
    initialSelectedTabId: String? = null
) {
    val currentOnTabsChange by rememberUpdatedState(onTabsChange)
    val currentOnResetDefaults by rememberUpdatedState(onResetDefaults)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    val draftState = rememberSaveable(
        initialSelectedTabId,
        saver = WorkoutDetailTabsDraftState.saver(
            externalTabs = tabs,
            onPersistTabs = { currentOnTabsChange(it) },
            onResetDefaults = { currentOnResetDefaults() }
        )
    ) {
        WorkoutDetailTabsDraftState(
            initialTabs = tabs,
            initialSelectedTabId = initialSelectedTabId,
            onPersistTabs = { currentOnTabsChange(it) },
            onResetDefaults = { currentOnResetDefaults() }
        )
    }

    SideEffect {
        draftState.updateCallbacks(
            onPersistTabs = { currentOnTabsChange(it) },
            onResetDefaults = { currentOnResetDefaults() }
        )
    }

    LaunchedEffect(tabs) {
        draftState.onExternalTabsChanged(tabs)
    }

    LaunchedEffect(
        draftState.currentTab.id,
        draftState.renameDraft,
        draftState.hasPendingRename,
        draftState.resetEpoch
    ) {
        if (draftState.hasPendingRename) {
            delay(RENAME_PERSIST_DEBOUNCE_MS)
            draftState.commitAndPersistRename(trimDraftUi = false)
        }
    }

    DisposableEffect(draftState) {
        onDispose {
            draftState.commitAndPersistRename(trimDraftUi = true)
        }
    }

    val effectiveTabs = draftState.localTabs
    val safeIndex = draftState.safeSelectedIndex
    val currentTab = draftState.currentTab
    val defaultTitleForCurrent = stringResource(currentTab.preset.defaultTitleRes)
    val initialTabBringIntoViewRequester = remember(initialSelectedTabId) { BringIntoViewRequester() }
    val handleDismiss: () -> Unit = {
        draftState.commitAndPersistRename(trimDraftUi = true)
        currentOnDismiss()
    }

    LaunchedEffect(initialSelectedTabId) {
        if (!initialSelectedTabId.isNullOrBlank()) {
            initialTabBringIntoViewRequester.bringIntoView()
        }
    }

    AppModalBottomSheet(
        onDismissRequest = handleDismiss,
        title = stringResource(R.string.workout_detail_tabs_config_title),
        icon = Icons.Default.Tune,
        actions = {
            AppDialogActions.Confirm(onConfirm = handleDismiss)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.workout_detail_tabs_config_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 1. Tab Selector Pills + Add Tab Action
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                effectiveTabs.forEachIndexed { index, tab ->
                    val isSelected = index == safeIndex
                    val title = resolveWorkoutDetailTabTitle(tab)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = if (isSelected) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier
                            .then(
                                if (tab.id == initialSelectedTabId) {
                                    Modifier.bringIntoViewRequester(initialTabBringIntoViewRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .clip(RoundedCornerShape(8.dp))
                            .semantics { selected = isSelected }
                            .testTag(WorkoutDetailTabsConfigTestTags.tabPill(tab.id))
                            .clickable { draftState.onSelectTab(index) }
                    ) {
                        Text(
                            text = "${index + 1}. $title",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                OutlinedButton(
                    onClick = { draftState.onAddCustomTab() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.workout_detail_tabs_add_tab),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 2. Selected Tab Controls: Rename, Move Left/Up, Move Right/Down, Delete
            TabRenameAndActionsRow(
                tabId = currentTab.id,
                resetEpoch = draftState.resetEpoch,
                renameDraft = draftState.renameDraft,
                defaultTitle = defaultTitleForCurrent,
                canMoveUp = safeIndex > 0,
                canMoveDown = safeIndex < effectiveTabs.lastIndex,
                canDelete = effectiveTabs.size > 1,
                onRenameInput = { draftState.onRenameInput(it) },
                onCommitRename = { draftState.commitAndPersistRename(trimDraftUi = true) },
                onCommitRenameIfPending = { draftState.commitRenameIfPending() },
                onMoveUp = { draftState.onMoveSelectedTab(safeIndex - 1) },
                onMoveDown = { draftState.onMoveSelectedTab(safeIndex + 1) },
                onDelete = { draftState.onDeleteSelectedTab() }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 3. Section Assignment & Ordering for Selected Tab
            Text(
                text = stringResource(R.string.workout_detail_tabs_sections_header),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )

            val activeSections = currentTab.normalizedSections
            val inactiveSections = remember(activeSections) {
                WorkoutDetailSectionType.entries.filter { it !in activeSections }
            }

            if (WorkoutDetailSectionType.MAP in activeSections) {
                Text(
                    text = stringResource(R.string.workout_detail_tabs_map_pinned_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val minMovableIdx = if (WorkoutDetailSectionType.MAP in activeSections) 1 else 0
            val reorderDragState = rememberReorderDragState(
                itemCount = activeSections.size,
                rowHeight = 44.dp,
                minIndex = minMovableIdx,
                onMoveItem = { from, to -> draftState.onMoveSection(from, to) }
            )

            // Active Sections (Reorderable, with MAP pinned at index 0)
            activeSections.forEachIndexed { secIdx, section ->
                val isMap = section == WorkoutDetailSectionType.MAP
                key(section) {
                    val isDragging = reorderDragState.draggingIndex == secIdx
                    val rowBg = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .reorderableRowElevation(secIdx, reorderDragState)
                            .clip(RoundedCornerShape(8.dp))
                            .background(rowBg)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReorderDragHandle(
                            index = secIdx,
                            dragState = reorderDragState,
                            isPinned = isMap,
                            pinnedContentDescription = stringResource(R.string.workout_detail_tabs_map_pinned_desc),
                            dragContentDescription = stringResource(R.string.action_drag_to_reorder)
                        )
                        Checkbox(
                            checked = true,
                            enabled = activeSections.size > 1,
                            onCheckedChange = { draftState.onToggleSection(section) }
                        )
                        Text(
                            text = stringResource(section.labelRes),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                        )
                    }
                }
            }

            // Unassigned Sections
            inactiveSections.forEach { section ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { draftState.onToggleSection(section) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(44.dp))
                    Checkbox(
                        checked = false,
                        onCheckedChange = { draftState.onToggleSection(section) }
                    )
                    Text(
                        text = stringResource(section.labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 4. Reset to Default Tabs Button
            OutlinedButton(
                onClick = { draftState.onResetDefaultsClick() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(WorkoutDetailTabsConfigTestTags.RESET_DEFAULTS_BUTTON),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.workout_detail_tabs_reset_defaults))
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Preview(name = "WorkoutDetailTabsConfigSheet - Light", showBackground = true)
@Preview(
    name = "WorkoutDetailTabsConfigSheet - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun WorkoutDetailTabsConfigSheetPreview() {
    ATrainingTrackerTheme {
        Surface {
            WorkoutDetailTabsConfigSheet(
                tabs = WorkoutDetailTabConfig.DEFAULT_TABS,
                onTabsChange = {},
                onResetDefaults = {},
                onDismiss = {}
            )
        }
    }
}
