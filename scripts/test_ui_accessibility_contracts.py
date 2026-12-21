"""UI 无障碍静态契约：可交互图标必须有可翻译语义标签，不能裸 null 或硬编码外文。"""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"


class AccessibilityContractsTest(unittest.TestCase):
    def test_proxy_password_toggle_has_localized_label(self):
        page = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt").read_text(encoding="utf-8")
        anchor = page.index("proxyPasswordVisible = !proxyPasswordVisible")
        block = page[anchor : anchor + 700]
        self.assertIn("common_hide_password", block)
        self.assertIn("common_show_password", block)
        self.assertNotIn("contentDescription = null", block)

    def test_provider_api_key_toggle_is_localized(self):
        page = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConfigure.kt").read_text(encoding="utf-8")
        self.assertNotIn('"隐藏 API Key"', page)
        self.assertNotIn('"显示 API Key"', page)
        self.assertIn("common_hide_password", page)
        self.assertIn("common_show_password", page)

    def test_password_labels_exist_in_all_locales(self):
        locales = sorted(RES.glob("values*/strings.xml"))
        self.assertGreaterEqual(len(locales), 9)
        for path in locales:
            root = ET.parse(path).getroot()
            for key in ("common_show_password", "common_hide_password"):
                entry = root.find(f"string[@name='{key}']")
                self.assertIsNotNone(entry, f"{path} missing {key}")
                self.assertTrue("".join(entry.itertext()).strip(), f"{path} empty {key}")


if __name__ == "__main__":
    unittest.main()
