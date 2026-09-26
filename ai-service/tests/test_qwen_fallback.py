import unittest
from unittest.mock import patch

import httpx

from app.config import Settings
from app.services.qwen import _generate_text


class QwenFallbackTest(unittest.TestCase):
    def test_tries_next_model_after_quota_error(self) -> None:
        settings = Settings(
            _env_file=None,
            DASHSCOPE_API_KEY="test-key",
            QWEN_MODELS="qwen-plus,glm-5",
        )
        responses = [
            httpx.Response(
                403,
                json={
                    "error": {
                        "code": "AllocationQuota.FreeTierOnly",
                        "message": "Free tier quota exhausted",
                    }
                },
            ),
            httpx.Response(200, json={"choices": [{"message": {"content": ' {"ok": true} '}}]}),
        ]

        with patch("app.services.qwen.httpx.post", side_effect=responses) as post:
            content, model = _generate_text("test", settings)

        self.assertEqual('{"ok": true}', content)
        self.assertEqual("glm-5", model)
        self.assertEqual(2, post.call_count)
        self.assertEqual("qwen-plus", post.call_args_list[0].kwargs["json"]["model"])
        self.assertFalse(post.call_args_list[0].kwargs["json"]["enable_thinking"])
        self.assertEqual("glm-5", post.call_args_list[1].kwargs["json"]["model"])
        self.assertNotIn("enable_thinking", post.call_args_list[1].kwargs["json"])

    def test_does_not_fallback_after_invalid_api_key(self) -> None:
        settings = Settings(
            _env_file=None,
            DASHSCOPE_API_KEY="invalid-key",
            QWEN_MODELS="qwen-plus,qwen-max",
        )
        response = httpx.Response(
            401,
            json={"error": {"code": "InvalidApiKey", "message": "Invalid API-key provided"}},
        )

        with patch("app.services.qwen.httpx.post", return_value=response) as post:
            with self.assertRaisesRegex(ValueError, "DASHSCOPE_API_KEY"):
                _generate_text("test", settings)

        post.assert_called_once()


if __name__ == "__main__":
    unittest.main()
