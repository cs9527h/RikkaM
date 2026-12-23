#!/usr/bin/env python3
"""Ensure RM4-added UI strings have real translations in every supported locale.

Key/placeholder parity is covered by check_strings_parity.py; this gate additionally
rejects English placeholder text left in non-English resources for RM4 surfaces
(model routing, offline OCR pack, automation center, chat layouts, rich media UI,
OCR overlay, and the previously untranslated settings labels).
"""
from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "app" / "src" / "main" / "res"
LOCALES = ["values-zh", "values-zh-rTW", "values-ja", "values-ko-rKR", "values-ru", "values-de", "values-ar", "values-th"]
PREFIXES = (
    "rm4_",
    "ocr_pack_",
    "assistant_page_model_routing",
    "assistant_page_routing_",
    "automation_center_",
    "setting_chat_layout_",
    "setting_rich_ui_",
    "developer_request_diagnostics_routing",
    "setting_model_page_ocr_pack",
    "setting_page_automation_desc",
)
EXPLICIT = {
    "extensions_page_agent_skills", "search_detail_api_url", "search_detail_api_key",
    "setting_asr_configure_websocket_url", "setting_asr_configure_base_url",
    "setting_provider_page_api_base_url", "setting_provider_page_api_key", "setting_provider_page_response_api",
    "tool_ui_shell", "tool_ui_shell_exit", "assistant_page_local_tools_phone_use_title",
    "skills_page_repo_url_label", "setting_media_page_workspace_id",
    "stats_page_cache_write_tokens", "stats_page_uncached_tokens", "chat_message_usage_cache_write",
    "quick_start_page_tab_general", "feedback_announcement_expand", "stats_page_source_image_generation",
    "setting_page_share_text", "favorite_page_tags_placeholder", "background_tasks_duration_minutes",
    "background_tasks_duration_hours", "workspace_ssh_editor_jump_host", "backup_page_s3_access_key_id",
    "backup_page_s3_secret_access_key", "backup_page_s3_path_style", "setting_asr_configure_api_key",
    "setting_asr_configure_resource_id", "setting_tts_page_api_key", "setting_tts_page_base_url",
    "setting_tts_page_voice_id", "assistant_page_body_key", "media_creation_page_summary_seed",
    "setting_page_automation_desc", "setting_provider_page_api_base_url",
}
# Format-only (identical in every language) or intentionally invariant tokens.
ALLOW_IDENTICAL = {"ocr_pack_progress", "assistant_page_top_p"}


def load(path: Path) -> dict[str, str]:
    root = ET.parse(path).getroot()
    return {e.get("name"): "".join(e.itertext()).strip() for e in root.findall("string") if e.get("name")}


def main() -> int:
    base = load(RES / "values" / "strings.xml")
    keys = sorted(k for k in base if k.startswith(PREFIXES) or k in EXPLICIT) or []
    keys = [k for k in keys if k not in ALLOW_IDENTICAL]
    failures: list[str] = []
    for loc in LOCALES:
        path = RES / loc / "strings.xml"
        if not path.exists():
            failures.append(f"{loc}: missing strings.xml")
            continue
        other = load(path)
        for key in keys:
            value = other.get(key)
            if value is None:
                failures.append(f"{loc}/{key}: missing")
            elif value == base[key]:
                failures.append(f"{loc}/{key}: still English placeholder {value!r}")
    if failures:
        print("RM4 i18n: FAIL")
        for item in failures[:80]:
            print(" -", item)
        if len(failures) > 80:
            print(f" ... and {len(failures) - 80} more")
        return 1
    print(f"RM4 i18n: PASS — {len(keys)} keys localized across {len(LOCALES)} locales")
    return 0


if __name__ == "__main__":
    sys.exit(main())
