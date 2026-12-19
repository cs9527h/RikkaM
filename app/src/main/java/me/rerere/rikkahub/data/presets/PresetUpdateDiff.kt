package me.rerere.rikkahub.data.presets

data class PresetFieldChange(val field: String, val before: String, val after: String)

enum class PresetUpdateAction {
    NONE,
    INSTALL,
    UPDATE,
    SKIPPED_USER_MODIFIED,
    SKIPPED_ROLLED_BACK,
    SKIPPED_DEPENDENCY_MISSING,
    UNAVAILABLE_DISABLED,
    REMOVED,
}

data class PresetUpdateDiffEntry(
    val presetId: String,
    val name: String,
    val kind: PresetKind,
    val installedVersion: Int,
    val targetVersion: Int,
    val changes: List<PresetFieldChange>,
    val dependency: String?,
    val dependencyMet: Boolean,
    val available: Boolean,
    val action: PresetUpdateAction,
    val reason: String,
)

data class PresetUpdateDiff(
    val entries: List<PresetUpdateDiffEntry>,
) {
    val actionable: List<PresetUpdateDiffEntry> get() = entries.filter { it.action == PresetUpdateAction.INSTALL || it.action == PresetUpdateAction.UPDATE }
    val skipped: List<PresetUpdateDiffEntry> get() = entries.filter { it.action != PresetUpdateAction.NONE && it.action != PresetUpdateAction.REMOVED && it !in actionable }
}

/** 更新前差异预览：只描述将要发生的安装/升级/跳过及字段变化，不修改任何文件或设置。 */
object PresetUpdatePlanner {
    fun diff(
        catalog: PresetCatalog,
        presetExtensions: List<PresetExtensionState>,
        installedServerIds: Set<String>,
        existingSkills: Set<String>,
        dependencyAvailable: (String) -> Boolean = { false },
    ): PresetUpdateDiff {
        val states = presetExtensions.associateBy { it.id }
        val serversById = installedServerIds.associateWith { true }
        return PresetUpdateDiff(catalog.items.map { item ->
            val state = states[item.id] ?: PresetExtensionState(id = item.id)
            val installed = when {
                item.kind == PresetKind.SKILL -> item.skillName != null && item.skillName in existingSkills
                item.kind == PresetKind.MCP && item.transport == "native" -> state.nativeApplied
                else -> state.serverId?.let { it in serversById } == true
            }
            val depMet = item.dependency.isNullOrBlank() || dependencyAvailable(item.dependency)
            val changes = catalogFieldChanges(item, state, installed, serversById[state.serverId])
            val action = when {
                state.removed -> PresetUpdateAction.REMOVED
                !depMet -> PresetUpdateAction.SKIPPED_DEPENDENCY_MISSING
                !item.available -> PresetUpdateAction.UNAVAILABLE_DISABLED
                !installed -> PresetUpdateAction.INSTALL
                state.pinnedVersion != null && state.installedVersion in 1 until item.version -> PresetUpdateAction.SKIPPED_ROLLED_BACK
                state.userModified && state.installedVersion in 1 until item.version -> PresetUpdateAction.SKIPPED_USER_MODIFIED
                state.installedVersion in 1 until item.version -> PresetUpdateAction.UPDATE
                changes.isNotEmpty() && !state.userModified -> PresetUpdateAction.UPDATE
                else -> PresetUpdateAction.NONE
            }
            val reason = when (action) {
                PresetUpdateAction.REMOVED -> "用户已删除，不自动恢复"
                PresetUpdateAction.SKIPPED_DEPENDENCY_MISSING -> "缺少依赖：${item.dependency}"
                PresetUpdateAction.UNAVAILABLE_DISABLED -> "当前不可用，不伪装为可安装"
                PresetUpdateAction.SKIPPED_USER_MODIFIED -> "用户修改过，升级不会覆盖"
                PresetUpdateAction.SKIPPED_ROLLED_BACK -> "已回滚并固定到版本 ${state.pinnedVersion}，不自动覆盖"
                PresetUpdateAction.INSTALL -> "尚未安装"
                PresetUpdateAction.UPDATE -> if (changes.isEmpty()) "版本 ${state.installedVersion} → ${item.version}" else "有 ${changes.size} 项差异"
                PresetUpdateAction.NONE -> "已是最新"
            }
            PresetUpdateDiffEntry(
                presetId = item.id,
                name = item.name,
                kind = item.kind,
                installedVersion = state.installedVersion,
                targetVersion = item.version,
                changes = changes,
                dependency = item.dependency,
                dependencyMet = depMet,
                available = item.available,
                action = action,
                reason = reason,
            )
        })
    }

    private fun catalogFieldChanges(
        item: PresetDefinition,
        state: PresetExtensionState,
        installed: Boolean,
        server: Boolean?,
    ): List<PresetFieldChange> = buildList {
        if (installed || state.installedVersion > 0) {
            if (state.installedVersion != item.version) {
                add(PresetFieldChange("version", state.installedVersion.toString(), item.version.toString()))
            }
            if (installed && item.kind == PresetKind.SKILL && item.skillName.isNullOrBlank()) {
                add(PresetFieldChange("skillName", "", "（缺失）"))
            }
            if (installed && item.kind == PresetKind.MCP && item.url.isNullOrBlank()) {
                add(PresetFieldChange("url", "", "（缺失）"))
            }
        }
    }
}
