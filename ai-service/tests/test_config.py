from pathlib import Path
import unittest

from app.config import PROJECT_ROOT, Settings


class SettingsPathTest(unittest.TestCase):
    def test_default_upload_root_is_independent_of_process_working_directory(self) -> None:
        settings = Settings(_env_file=None)

        self.assertEqual(
            (PROJECT_ROOT / "backend" / "uploads").resolve(),
            settings.upload_root,
        )
        self.assertTrue(settings.upload_root.is_absolute())
        self.assertEqual(Path("backend/uploads"), settings.upload_root.relative_to(PROJECT_ROOT))

    def test_chat_models_are_ordered_trimmed_and_deduplicated(self) -> None:
        settings = Settings(
            _env_file=None,
            QWEN_MODEL="legacy-model",
            QWEN_MODELS=" qwen-plus-2025-07-28, qwen-max, qwen-plus-2025-07-28, glm-5 ",
        )

        self.assertEqual(
            ["qwen-plus-2025-07-28", "qwen-max", "glm-5"],
            settings.chat_models,
        )

    def test_chat_models_fall_back_to_legacy_single_model(self) -> None:
        settings = Settings(
            _env_file=None,
            QWEN_MODEL="legacy-model",
            QWEN_MODELS="",
        )

        self.assertEqual(["legacy-model"], settings.chat_models)


if __name__ == "__main__":
    unittest.main()
