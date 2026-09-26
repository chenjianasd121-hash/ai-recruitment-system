import unittest
from datetime import date

from app.services.resume_postprocessor import calculate_formal_work_months, extract_name, normalize_resume_data


class ResumePostprocessorTest(unittest.TestCase):
    def test_extracts_explicit_labeled_name(self):
        name, source, confidence = extract_name("个人简历\n姓名：张三\n求职方向：Java开发")

        self.assertEqual("张三", name)
        self.assertIn("姓名", source)
        self.assertGreaterEqual(confidence, 0.95)

    def test_does_not_treat_job_title_as_name(self):
        name, _, _ = extract_name("个人简历\nJava后端工程师\n电话：13900000000")

        self.assertEqual("", name)

    def test_calculates_union_of_formal_work_months_only(self):
        experiences = [
            {"experienceNature": "正式工作", "startDate": "2022-07", "endDate": "2024-06"},
            {"experienceNature": "正式工作", "startDate": "2024-01", "endDate": "至今"},
            {"experienceNature": "实习经历", "startDate": "2021-01", "endDate": "2021-12"},
        ]

        months = calculate_formal_work_months(experiences, date(2026, 8, 1))

        self.assertEqual(50, months)

    def test_overrides_ai_duration_when_dated_work_is_available(self):
        data, warnings = normalize_resume_data({
            "name": "李雷",
            "workYears": 2,
            "workMonths": 0,
            "experiences": [
                {"experienceNature": "正式工作", "companyName": "示例公司", "position": "开发工程师",
                 "startDate": "2022-07", "endDate": "至今", "description": "负责后端开发"}
            ],
            "evidences": [],
        }, "李雷\n2022年7月至今 示例公司", date(2026, 8, 1))

        self.assertEqual(4, data["workYears"])
        self.assertEqual(2, data["workMonths"])
        self.assertTrue(any("校正" in warning for warning in warnings))
        self.assertTrue(any(item["evidenceType"] == "IDENTITY" for item in data["evidences"]))

    def test_discards_subjective_ai_skill_scores_but_keeps_evidence(self):
        data, _ = normalize_resume_data({
            "skills": [{
                "skillName": "Java",
                "skillType": "编程语言",
                "level": 95,
                "weight": 80,
                "requiredLevel": 60,
                "evidence": "负责 Java 后端服务开发",
            }],
        }, "负责 Java 后端服务开发")

        self.assertEqual(0, data["skills"][0]["level"])
        self.assertEqual(0, data["skills"][0]["weight"])
        self.assertEqual(0, data["skills"][0]["requiredLevel"])
        self.assertEqual("负责 Java 后端服务开发", data["skills"][0]["evidence"])


if __name__ == "__main__":
    unittest.main()
