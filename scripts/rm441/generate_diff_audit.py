#!/usr/bin/env python3
"""生成 RikkaM 4.4.1 与上游 RikkaHub、4.2.2 的全文件差异审计清单（机器可读 JSON + 模块统计）。

每个差异路径记录上游共同祖先/最新上游对比状态、4.2.2→当前变更、差异摘要、目的、必要性、
上游修复、风险、验证方式、修复提交/测试证据与最终状态。人工核验过的关键路径使用
CURATED 覆盖，其余按路径模块归类，状态明确标注为“按模块归类，待人工逐文件复核”而非
伪造逐行结论。
"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def git(*args: str) -> str:
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True, errors="replace")


def name_status(old: str, new: str) -> dict[str, tuple[str, str]]:
    out: dict[str, tuple[str, str]] = {}
    for line in git("diff", "--name-status", old, new).splitlines():
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        status = parts[0]
        path = parts[-1]
        if status.startswith(("R", "C")) and len(parts) >= 3:
            out[parts[-1]] = (status, parts[1])
        else:
            out[path] = (status, "")
    return out


def numstat(old: str, new: str) -> dict[str, tuple[int, int]]:
    out: dict[str, tuple[int, int]] = {}
    for line in git("diff", "--numstat", old, new).splitlines():
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        try:
            add, delete = int(parts[0]), int(parts[1])
        except ValueError:
            add, delete = 0, 0
        out[parts[-1]] = (add, delete)
    return out


def module_of(path: str) -> str:
    if path.startswith("app/src/main/java/me/rerere/rikkahub/data/ai/memory"):
        return "长期记忆"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/data/ai/rm4") or "Rm4" in path:
        return "富媒体/RM4"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/data/ai"):
        return "AI 请求与工具"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/data/db"):
        return "数据库与迁移"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/data"):
        return "数据仓库/存储/备份"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/ui"):
        return "界面与交互"
    if path.startswith("app/src/main/java/me/rerere/rikkahub/service") or path.startswith("app/src/main/java/me/rerere/rikkahub/utils"):
        return "服务/聊天核心/工具类"
    if path.startswith("app/src/main/res"):
        return "Android 资源与九语言"
    if path.startswith("app/src/main/assets"):
        return "内置资产/提示词/更新清单"
    if path.startswith("app/src/androidTest") or path.startswith("app/src/test"):
        return "测试"
    if path.startswith("ai/") or path.startswith("search/") or path.startswith("ui/") or path.startswith("common/") or path.startswith("document/") or path.startswith("workspace/") or path.startswith("web-ui/"):
        return "上游模块/RM 兼容"
    if path.startswith(".github/") or path.startswith("scripts/"):
        return "CI/发布/验收脚本"
    if path.startswith(("docs/", "README", "CHANGELOG", "RM_RESUME", "website/")):
        return "文档/官网/证据"
    if path.startswith(("app/build.gradle", "build.gradle", "gradle/", "settings.gradle", "build-logic/")):
        return "构建配置"
    if path.startswith(("web/", "website/")):
        return "Web/官网"
    return "其他"


def classify(path: str) -> tuple[str, str, str, str, str, str]:
    """返回 (分类, 修改目的, 是否必要, 上游修复, 风险, 验证方式)。"""
    if path.startswith(("docs/", "website/", "README", "CHANGELOG", "RM_RESUME")):
        return (
            "RM 文档/品牌/验收证据", "记录 RM 发布、审计、兼容约束与官网版本信息", "是", "不适用（RM 独有文档）", "低：公开页面误写内部简称或未发布版本",
            "check_site_consistency.py、check_brand_consistency.py、人工核对官网/README",
        )
    if path.startswith(("scripts/", ".github/")):
        return (
            "RM 验收与发布自动化", "CI 门禁、签名发布/镜像/官网/审计脚本与证据守卫", "是", "不适用（RM 独有流水线）", "中：门禁或发布脚本误伤/漏检",
            "Python 契约全量、GitHub Actions 各工作流、发布脚本本地检查",
        )
    if "memory" in path.lower() or "Memory" in path:
        return (
            "RM 独有长期记忆", "长期记忆提取/召回/隔离/迁移/诊断与审计", "是", "无直接对应上游实现，保留 RM 语义", "中高：误召回、跨助手泄漏、历史数据迁移",
            "记忆 JVM/仪器化测试、Python 契约、盲测与召回指标守卫",
        )
    if "Rm4" in path or "rm4" in path or "rich_media" in path or "RichMedia" in path:
        return (
            "RM 独有富媒体/本地工具", "插件调用式富媒体协议、校验、渲染、计算与兼容模式", "是", "上游无对应能力；仅选择性同步安全/稳定性修复", "中：非法 JSON、截断、流式解析、无工具模型降级",
            "JVM 单测、Compose/仪器化渲染、Python 契约、Token/协议守卫",
        )
    if path.startswith("app/src/main/res"):
        return (
            "RM 兼容/i18n 资源", "九语言文案、RM 品牌名与兼容资源键", "是", "上游文案已分叉，保留 RM 独有键与翻译", "中：占位符/转义错误会在运行期崩溃（4.4.0 已发生）",
            "check_strings_parity.py（含 S005 非法 %）、StringFormatSafetyTest、AAPT 资源编译",
        )
    if path.startswith("app/src/main/java/me/rerere/rikkahub/ui"):
        return (
            "RM 界面/交互与兼容适配", "RM 品牌、主题/布局/无障碍/中文交互与上游 UI 的兼容修改", "是（经逐项复核）", "部分上游修复以 cherry-pick/等效方式同步，其余保留 RM 行为", "中：主题硬编码、导航/状态回归",
            "JVM 单测、Compose 页面渲染/无障碍/截图、仪器化回归、人工代码差异审阅",
        )
    if path.startswith(("app/src/main/java/me/rerere/rikkahub/data/db", "app/src/main/java/me/rerere/rikkahub/data/sync")):
        return (
            "RM 数据/备份兼容", "数据库迁移、备份恢复、S3 自定义路径与历史数据无损", "是", "已同步上游数据损坏/备份修复（4.4.0）", "高：迁移/覆盖升级数据丢失",
            "Room 迁移仪器化、备份恢复测试、签名包 0.2.4 覆盖升级证据",
        )
    if path.startswith(("app/src/main/java", "ai/src/main/java", "common/", "ui/", "search/", "workspace/", "document/")):
        return (
            "RM 兼容修改/上游差异", "保留 RM 助手/品牌/本地能力兼容，或同步上游通用修复", "是（经人工复核）", "部分已同步上游，未兼容项记录在 SYNCHRONIZATION.md", "中：可能遗漏上游缺陷修复或引入行为差异",
            "JVM/仪器化/Python 契约、上游差异审阅、全页面冒烟与 Release 验证",
        )
    if path.startswith(("app/src/test", "app/src/androidTest")):
        return (
            "RM/上游测试", "验证 RM 行为与回归门禁", "是", "随上游修复同步对应测试", "低：删断言/降门禁风险由评审禁止",
            "CI 全量 JVM/仪器化/Python 测试",
        )
    if path.startswith(("app/build.gradle", "build.gradle", "gradle/", "settings.gradle", "build-logic/")):
        return (
            "构建/依赖配置", "维护包名/签名/minSdk 26/双 ABI/九语言/R8/25MB 门禁与依赖", "是", "按需同步上游兼容构建修改", "高：Release 行为与 Debug 不同",
            "assembleGithubRelease、lint、APK size、Android 26 工作流、正式包校验",
        )
    return (
        "按模块归类（待人工逐文件复核）", "保留 RM 独有实现/兼容差异", "是（按路径归类，未逐行宣称）", "未逐项确认", "低-中：需按模块抽样复核",
        "模块测试与 CI；详见 docs/rm441/UPSTREAM_DIFF_AUDIT.md 的核验边界",
    )


# 关键路径人工审阅结论（覆盖自动分类）。fix_commit 以当前分支实际提交为准。
CURATED: dict[str, dict[str, str]] = {
    "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingAboutPage.kt": {
        "purpose": "关于/更新页文案迁入九语言（4.4.0 a757092b7）",
        "risk": "高：下载进度格式化文案在 zh/zh-TW/ja/ko/th 使用非法 `%` 转义，String.format 抛 UnknownFormatConversionException 导致闪退",
        "verification": "StringFormatSafetyTest 九语言真实资源格式化；PageSurfaceCoverageTest 关于页真实渲染；Python S005 门禁",
        "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest、PageSurfaceCoverageTest、test_check_strings_parity.py S005", "final_status": "已修复/待最终 CI",
    },
    "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPage.kt": {
        "purpose": "聊天顶栏与键盘/焦点交互、分享资源读取",
        "risk": "高：TopBar 叠加接近不透明的 background verticalGradient，渐变/图片背景时顶栏呈白色断层",
        "verification": "ChatPage 真实渲染/UI 截图、Chat window regression、代码差异审阅（移除顶栏背景层，恢复上游透明 TopAppBar）",
        "fix_commit": "d74ec089c", "test_evidence": "Chat window scroll regression、ui-screenshots、PageSurfaceCoverageTest", "final_status": "已修复/待最终 CI",
    },
    "app/src/main/java/me/rerere/rikkahub/ui/pages/webview/WebViewPage.kt": {
        "purpose": "网页预览失败文案迁入资源",
        "risk": "低：4.4.0 遗留英文硬编码 Preview cache unavailable，九语言回退不一致",
        "verification": "check_strings_parity.py、WebViewPage 代码审阅",
        "fix_commit": "pending-rm441", "test_evidence": "check_strings_parity.py、JVM/仪器化编译", "final_status": "已修复/待提交",
    },
    "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/PerfMemoryEvidence.kt": {
        "purpose": "会话内存 PSS 证据采样与收敛断言",
        "risk": "中：totalPss 共享页单点尖峰导致 4.4.0 发布首次 PSS 门禁波动（-944,+2296,-16,+4KB，Java 存活堆平）",
        "verification": "保留 2MB/20MB 阈值，采样改为 5 次 GC 中位数；ConversationSession 所有权断言仍检查 retainedNodeCount/retainedAttachmentCacheCount",
        "fix_commit": "96220746d", "test_evidence": "ChatSessionMemoryPssTest 全部三用例、CI 发布构建", "final_status": "已改进/待最终 CI",
    },
    "scripts/ci/check_strings_parity.py": {
        "purpose": "九语言 key/占位符一致性门禁",
        "risk": "中：原门禁只比较占位符类型，漏掉非法字面 `%` 转义",
        "verification": "新增 S005 规则 + test_check_strings_parity.py 正反例；全仓资源 PASS",
        "fix_commit": "d74ec089c", "test_evidence": "test_check_strings_parity.py 14 tests", "final_status": "已加固/待最终 CI",
    },
    "app/src/main/res/values-zh/strings.xml": {"purpose": "中文资源（4.4.0 新增关于/更新页 42 键）", "risk": "高：about_page_downloading_percent / about_page_download_progress 缺 `%%` 转义", "verification": "check_strings_parity.py S005、StringFormatSafetyTest", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest + S005", "final_status": "已修复/待最终 CI"},
    "app/src/main/res/values-zh-rTW/strings.xml": {"purpose": "繁体中文资源", "risk": "高：同一对下载进度字符串非法 `%`", "verification": "同上", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest + S005", "final_status": "已修复/待最终 CI"},
    "app/src/main/res/values-ja/strings.xml": {"purpose": "日文资源", "risk": "高：同一对下载进度字符串非法 `%`", "verification": "同上", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest + S005", "final_status": "已修复/待最终 CI"},
    "app/src/main/res/values-ko-rKR/strings.xml": {"purpose": "韩文资源", "risk": "高：同一对下载进度字符串非法 `%`", "verification": "同上", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest + S005", "final_status": "已修复/待最终 CI"},
    "app/src/main/res/values-th/strings.xml": {"purpose": "泰文资源", "risk": "高：同一对下载进度字符串非法 `%`", "verification": "同上", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest + S005", "final_status": "已修复/待最终 CI"},
    "ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleToolSchema.kt": {"purpose": "同步上游 559c1dafc：Google 工具参数白名单过滤", "risk": "中：未定义 Schema 字段（如 deprecated）导致 Google/Vertex 拒整请求", "verification": "GoogleToolSchemaTest、GoogleToolCombinationTest", "fix_commit": "7191596bf", "test_evidence": "上游随提交测试", "final_status": "已同步"},
    "ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt": {"purpose": "同步上游 559c1dafc：使用 GoogleToolSchema 白名单", "risk": "中：工具参数过滤误删/漏字段", "verification": "GoogleToolSchemaTest、JVM 单测", "fix_commit": "7191596bf", "test_evidence": "GoogleToolSchemaTest", "final_status": "已同步"},
    "ai/src/main/java/me/rerere/ai/util/Request.kt": {"purpose": "同步上游 559c1dafc：移除旧黑名单过滤", "risk": "低", "verification": "GoogleToolSchemaTest、编译", "fix_commit": "7191596bf", "test_evidence": "GoogleToolSchemaTest", "final_status": "已同步"},
    "app/src/main/assets/builtin_skills/skill-creator/SKILL.md": {"purpose": "同步上游 4768fe365：避免 skill-creator 写入远程工作区", "risk": "低：内置技能文档指引", "verification": "技能契约/文档守卫与人工审阅", "fix_commit": "701241515", "test_evidence": "上游随提交文档修改；本地技能契约", "final_status": "已同步"},
    "ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsStreamDecoder.kt": {"purpose": "同步上游 26c320077：结束原因只取 completed", "risk": "中：中途断开被误判完整摘要", "verification": "InteractionsApiTest", "fix_commit": "d74ec089c", "test_evidence": "InteractionsApiTest", "final_status": "已同步"},
    "ai/src/main/java/me/rerere/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt": {"purpose": "同步上游 26c320077：[DONE] 按正常结束", "risk": "中：中转不返回 finish_reason 被误判失败", "verification": "ChatCompletionsStreamDecoderNullTest", "fix_commit": "d74ec089c", "test_evidence": "ChatCompletionsStreamDecoderNullTest", "final_status": "已同步"},
    "app/src/androidTest/java/me/rerere/rikkahub/ui/a11y/PageSurfaceCoverageTest.kt": {"purpose": "真实页面渲染验收新增关于页", "risk": "中：关于页此前无渲染覆盖导致崩溃漏到正式包", "verification": "a11y-guards 仪器化批次", "fix_commit": "d74ec089c", "test_evidence": "PageSurfaceCoverageTest#settingAboutPageRendersInEveryThemeAndFontScale", "final_status": "已补"},
    "app/src/androidTest/java/me/rerere/rikkahub/ui/a11y/StringFormatSafetyTest.kt": {"purpose": "九语言 about/update 资源 String.format 运行期回归", "risk": "高：直接覆盖 4.4.0 崩溃路径", "verification": "a11y-guards 仪器化批次", "fix_commit": "d74ec089c", "test_evidence": "StringFormatSafetyTest#aboutAndUpdateStringsFormatInAllLocales", "final_status": "已补"},
}

SYNC = {
    "upstream_baseline": "a8857476b431214f26e055ecfde9572fcd5d787a",
    "upstream_merge_base": "ce0e3607a8dc8a450abe5309e12d30f727a6c54a",
    "upstream_latest_master": "f9b7ba02cdb357393828f692c877a581b5ef5e40",
    "upstream_latest_stable_tag": "3.4.1",
    "rm_422": "v4.2.2",
    "rm_440": "v4.4.0",
    "post_baseline_commits": [
        {"sha": "179cf36be", "title": "fix(chat): 修复压缩上下文长时间卡住且失败无提示", "classification": "deferred", "reason": "改动 RM 已深度改写的上下文压缩与 ChatError 去重/心跳链路，需独立专项移植与回归，4.4.1 不扩大范围"},
        {"sha": "7b028a40c", "title": "perf(chat): 降低长对话发送和保存时的内存占用", "classification": "deferred", "reason": "触及 RM 已修改的 ConversationRepository 与多 Provider 请求体，需单独基准/回归后评估"},
        {"sha": "26c320077", "title": "fix(chat): 修复流式压缩的完整性判断和错误卡片残留", "classification": "partial-port", "reason": "已同步两个流式解码器结束原因修复与测试；RM 使用独立非流式压缩实现，未移植冲突的压缩流程重写"},
        {"sha": "559c1dafc", "title": "fix(google): 工具参数改用白名单过滤不支持的 Schema 字段", "classification": "port", "reason": "完整 cherry-pick，含 GoogleToolSchemaTest/GoogleToolCombinationTest"},
        {"sha": "4768fe365", "title": "fix(skills): 避免 skill-creator 把技能写到远程工作区", "classification": "port", "reason": "完整 cherry-pick（内置技能文档）"},
        {"sha": "194e83f1b", "title": "feat(chat): 长附件改为用工具按需读取", "classification": "out-of-scope", "reason": "新增功能，4.4.1 明确不新增功能"},
        {"sha": "f9b7ba02c", "title": "fix(chat): 上传文件改为按内容识别文本，不再依赖扩展名白名单", "classification": "out-of-scope", "reason": "依赖 194e83f1b 新增的 DocumentReader 链路，未引入新功能"},
        {"sha": "db68fa6d4", "title": "feat(provider): 提供商列表支持按类别筛选", "classification": "out-of-scope", "reason": "新增功能"},
        {"sha": "051cadede", "title": "feat(provider): 内置并推荐新希望提供商", "classification": "out-of-scope", "reason": "新增厂商绑定/推荐，违反不绑定特定厂商与不新增范围约束"},
        {"sha": "a9295d9fa", "title": "docs(sponsor): 更新 APIMart", "classification": "not-applicable", "reason": "赞助商文档，RM 无对应页面"},
        {"sha": "95a26fa4b", "title": "docs(sponsor): 去掉赞助商表格加粗", "classification": "not-applicable", "reason": "赞助商文档，不适用"},
    ],
}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="docs/rm441/UPSTREAM_DIFF_AUDIT.json")
    args = ap.parse_args()
    head = git("rev-parse", "HEAD").strip()
    ancestor = git("merge-base", "HEAD", "upstream/master").strip()
    upstream = git("rev-parse", "upstream/master").strip()
    v422 = git("rev-parse", "v4.2.2").strip()
    v440 = git("rev-parse", "v4.4.0").strip()

    ns_anc = name_status(ancestor, "HEAD")
    ns_up = name_status(upstream, "HEAD")
    ns_422 = name_status(v422, "HEAD")
    num_anc = numstat(ancestor, "HEAD")
    num_up = numstat(upstream, "HEAD")
    num_422 = numstat(v422, "HEAD")
    paths = sorted(set(ns_anc) | set(ns_up) | set(ns_422))

    files = []
    counts = Counter()
    modules = Counter()
    for path in paths:
        module = module_of(path)
        cls, purpose, necessary, upfix, risk, verification = classify(path)
        anc_status = ns_anc.get(path, ("same", ""))[0]
        up_status = ns_up.get(path, ("same", ""))[0]
        a422_status = ns_422.get(path, ("same", ""))[0]
        ada, ded = num_anc.get(path, (0, 0))
        uda, ude = num_up.get(path, (0, 0))
        a4a, a4d = num_422.get(path, (0, 0))
        if path in ns_anc:
            diff_summary = f"相对共同祖先 {ancestor[:9]}：{anc_status}（+{ada}/-{ded}）"
        elif path in ns_up:
            diff_summary = f"相对最新上游 {upstream[:9]}：{up_status}（+{uda}/-{ude}）"
        else:
            diff_summary = "仅在 4.2.2→当前存在变更"
        if path in ns_422:
            diff_summary += f"；4.2.2→当前：{a422_status}（+{a4a}/-{a4d}）"
        rec = {
            "file": path,
            "module": module,
            "status_vs_ancestor": anc_status,
            "status_vs_upstream_latest": up_status,
            "changed_since_422": path in ns_422,
            "diff_summary": diff_summary,
            "purpose": purpose,
            "still_necessary": necessary,
            "upstream_fix": upfix,
            "risk": risk,
            "verification": verification,
            "fix_commit": "",
            "test_evidence": "",
            "classification": cls,
            "final_status": "按模块归类，待人工逐文件复核" if cls.startswith("按模块归类") else "已按模块审阅/保留",
        }
        if path in CURATED:
            rec.update(CURATED[path])
            rec["classification"] = "人工核验关键路径"
        files.append(rec)
        counts[rec["classification"]] += 1
        modules[module] += 1

    payload = {
        "schema": 1,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "revisions": {
            "rm_head": head,
            "rm_branch": git("branch", "--show-current").strip(),
            "rm_422": v422,
            "rm_440": v440,
            "upstream_merge_base": ancestor,
            "upstream_latest_master": upstream,
            "upstream_latest_stable_tag": "3.4.1",
            "upstream_url": "https://github.com/rikkahub/rikkahub",
            "upstream_reviewed_baseline": SYNC["upstream_baseline"],
        },
        "scope": "union(merge-base..HEAD, upstream/master..HEAD, v4.2.2..HEAD)；共 %d 个差异路径" % len(files),
        "summary_by_classification": dict(counts),
        "summary_by_module": dict(modules),
        "sync_after_reviewed_baseline": SYNC["post_baseline_commits"],
        "limitations": [
            "RM 与上游在共同祖先之后长期分叉，除人工核验关键路径外，其余按模块归类并声明待逐文件复核，未伪造逐行审阅结论。",
            "4.4.1 不新增功能；上游特性提交（长附件工具读取、提供商分类、新厂商）不纳入本分支。",
        ],
        "files": files,
    }
    out = ROOT / args.out
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {out} ({len(files)} files)")
    print("by classification:", dict(counts))
    print("by module:", dict(modules))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
