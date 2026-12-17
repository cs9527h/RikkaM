import tempfile
import unittest
from pathlib import Path

from scripts.ci.check_module_boundaries import check


def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


class ModuleBoundaryTest(unittest.TestCase):
    def fixture(self, files: dict[str, str]) -> Path:
        root = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        defaults = {
            "settings.gradle.kts": 'include(":app")\ninclude(":ai")\ninclude(":common")\n',
            "app/build.gradle.kts": 'dependencies { implementation(project(":ai")); implementation(project(":common")) }\n',
            "ai/build.gradle.kts": 'dependencies { implementation(project(":common")) }\n',
            "common/build.gradle.kts": "dependencies { }\n",
        }
        defaults.update(files)
        for rel, content in defaults.items():
            write(root / rel, content)
        return root

    def test_current_shape_passes(self):
        self.assertEqual([], check(self.fixture({})))

    def test_core_module_cannot_depend_on_optional_runtime(self):
        root = self.fixture({
            "settings.gradle.kts": 'include(":app")\ninclude(":ai")\ninclude(":common")\ninclude(":terminal")\n',
            "ai/build.gradle.kts": 'dependencies { implementation(project(":common")); implementation(project(":terminal")) }\n',
            "terminal/build.gradle.kts": "dependencies { }\n",
        })
        errors = check(root)
        self.assertTrue(any("optional runtime :terminal" in e for e in errors), errors)

    def test_non_app_cannot_depend_on_app_and_undeclared_fails(self):
        root = self.fixture({
            "ai/build.gradle.kts": 'dependencies { implementation(project(":common")); implementation(project(":app")); implementation(project(":ghost")) }\n',
        })
        errors = check(root)
        self.assertTrue(any("must not depend on :app" in e for e in errors), errors)
        self.assertTrue(any("undeclared module :ghost" in e for e in errors), errors)

    def test_common_must_stay_local_dependency_free(self):
        root = self.fixture({
            "common/build.gradle.kts": 'dependencies { implementation(project(":ai")) }\n',
        })
        errors = check(root)
        self.assertTrue(any(":common must remain dependency-free" in e for e in errors), errors)

    def test_comments_are_ignored(self):
        root = self.fixture({
            "ai/build.gradle.kts": '// implementation(project(":terminal"))\ndependencies { implementation(project(":common")) }\n',
        })
        self.assertEqual([], check(root))


if __name__ == "__main__":
    unittest.main()
