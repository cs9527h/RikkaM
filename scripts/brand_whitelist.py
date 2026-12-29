"""RikkaM 品牌一致性门禁白名单。

旧品牌名 `Rikkahub-M` / `RikkaHub-M` 只允许出现在下面四类位置：
1. 内部兼容标识（改了会丢数据、断更新或破坏 Intent/备份兼容）；
2. 过渡期双名兼容代码与测试（新名正式、旧名兼容）；
3. 上游 RikkaHub 署名；
4. 历史发布证据（历史 Release / 审计 / 性能 / 验收 / 归档 / 交付台账等）。
除此之外的公开位置出现旧品牌名会被 `scripts/check_brand_consistency.py` 拦下。
"""

# 兼容代码 / 双名兼容脚本：只允许出现旧文件名本身或旧默认目录，不允许旧仓库链接
COMPAT_CODE_PATHS = (
    "app/src/main/java/me/rerere/rikkahub/utils/UpdateParsing.kt",
    "app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt",
    ".github/workflows/release.yml",
    "scripts/publish_update_mirror.sh",
    "scripts/verify_update_mirror.py",
    "scripts/compare-installed-screens.sh",  # 升级验证识别双名同字节资产，只安装正式名
    "scripts/sync_readme_release.py",
    "scripts/ci/acceptance_manifest.py",
    "scripts/ci/rm072_exceptions.tsv",
)

# 测试夹具与兼容性测试：测试样例里的旧名不算公开品牌
TEST_PATHS_PREFIXES = (
    "app/src/test/",
    "app/src/androidTest/",
    "scripts/test_",
)

# 门禁脚本自身：必须写出旧品牌名作为检测字面量
GATE_SELF_PATHS = (
    "scripts/brand_whitelist.py",
    "scripts/check_brand_consistency.py",
    "scripts/check_site_consistency.py",
)

# 解释改名规则/兼容策略的文档：正文必然引用旧名与旧资产名
POLICY_DOC_PATHS = (
    "docs/BRAND.md",
    "docs/RELEASE_POLICY.md",
    "docs/ROADMAP.md",
)

# 历史发布证据：原样保留，禁止改写
HISTORICAL_PREFIXES = (
    "docs/releases/",
    "docs/audit/",
    "docs/perf/",
    "docs/verification/",
    "docs/archive/",
    "docs/acceptance/",
    "docs/upstream/",
    "docs/references/",
    "dist221/",
    "tools/update-mirror/out/",
)
HISTORICAL_FILES = (
    "CHANGELOG_MATE.md",
    "RM_RESUME.md",
    "docs/QUALITY_LEDGER.md",
    "docs/MEMORY_PROMPT_CACHE.md",
    "docs/OPTIMIZATION_PLAN.md",
    "docs/ROADMAP_0_5_0.md",
    "docs/RM_3.0.0_REQUIREMENTS.md",
    "docs/RM_VS_RB_FILE_DIFF.md",
    "docs/RM3_DELIVERY_LEDGER.md",
    "docs/rm440/DEBT_CLEANUP.md",
    "docs/internal/DEVICE_ACCEPTANCE_2.0.0.md",
    "scripts/verify_release_2_3_0.sh",
    "scripts/verify_release_2_3_1.sh",
    "scripts/verify_release_2_3_2.sh",
    "scripts/verify_release_2_3_3.sh",
    "scripts/verify_release_2_3_4.sh",
)

# 历史已发布资产名与内部持久化默认目录：出现在任何文档/README 里都合法
ALLOWED_LITERAL_PATTERNS = (
    r"Rikkahub-M-\d+\.\d+(?:\.\d+)*(?:-[0-9A-Za-z.]+)?\.apk",
    r"Rikkahub-M_backups",
    r"rikkahub_mate_[A-Za-z0-9_]+",
)


def is_whitelisted(path: str) -> bool:
    if path in COMPAT_CODE_PATHS or path in GATE_SELF_PATHS or path in POLICY_DOC_PATHS or path in HISTORICAL_FILES:
        return True
    if path.startswith(HISTORICAL_PREFIXES):
        return True
    if path.startswith(TEST_PATHS_PREFIXES):
        return True
    return False
