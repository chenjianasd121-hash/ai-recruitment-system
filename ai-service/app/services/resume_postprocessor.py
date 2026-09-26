import re
from datetime import date
from typing import Any


_NAME_LABEL = re.compile(r"(?:姓名|姓\s*名|Name)\s*[:：]\s*([\u4e00-\u9fff·]{2,8})", re.IGNORECASE)
_PLAIN_CHINESE_NAME = re.compile(r"^[\u4e00-\u9fff]{2,4}$")
_DATE_PART = re.compile(r"^(\d{4})(?:\s*[年./-]\s*(\d{1,2}))?\s*月?$")
_PRESENT_VALUES = {"至今", "现在", "今", "present", "current", "now"}
_NON_NAME_TEXT = {
    "个人简历", "求职简历", "简历", "个人信息", "基本信息", "联系方式", "求职意向",
    "教育经历", "工作经历", "项目经历", "专业技能", "自我评价", "个人优势",
}
_TITLE_KEYWORDS = (
    "工程师", "开发", "经理", "顾问", "架构师", "设计师", "运营", "测试", "产品",
    "实习生", "求职", "简历", "应聘", "方向", "岗位", "专业", "大学", "学院",
)


def normalize_resume_data(data: dict[str, Any], raw_text: str, today: date | None = None) -> tuple[dict[str, Any], list[str]]:
    normalized = dict(data or {})
    warnings: list[str] = []
    reference_date = today or date.today()

    _remove_subjective_skill_scores(normalized)

    name = _text(normalized.get("name"))
    source_text = _name_source(raw_text, name) if name else ""
    confidence = 0.9 if source_text else 0.75
    if not name:
        name, source_text, confidence = extract_name(raw_text)
        if name:
            normalized["name"] = name
            warnings.append("AI未返回姓名，已根据简历中的明确姓名格式补全")
    if name and source_text:
        _append_identity_evidence(normalized, name, source_text, confidence)

    calculated_months = calculate_formal_work_months(normalized.get("experiences"), reference_date)
    if calculated_months > 0:
        ai_months = max(0, _integer(normalized.get("workYears"))) * 12 + max(0, _integer(normalized.get("workMonths")))
        normalized["workYears"] = calculated_months // 12
        normalized["workMonths"] = calculated_months % 12
        normalized["workDurationSource"] = "CALCULATED_FROM_DATED_WORK_EXPERIENCES"
        normalized["workDurationConfidence"] = 1.0
        if ai_months > 0 and abs(ai_months - calculated_months) >= 6:
            warnings.append(f"AI汇总工作时长为{ai_months}个月，已按经历日期校正为{calculated_months}个月")

    return normalized, warnings


def _remove_subjective_skill_scores(data: dict[str, Any]) -> None:
    skills = data.get("skills")
    if not isinstance(skills, list):
        return
    normalized_skills: list[Any] = []
    for item in skills:
        if not isinstance(item, dict):
            normalized_skills.append(item)
            continue
        skill = dict(item)
        skill["level"] = 0
        skill["weight"] = 0
        skill["requiredLevel"] = 0
        normalized_skills.append(skill)
    data["skills"] = normalized_skills


def extract_name(raw_text: str) -> tuple[str, str, float]:
    text = raw_text or ""
    match = _NAME_LABEL.search(text[:3000])
    if match and _valid_name(match.group(1)):
        source = match.group(0).strip()
        return match.group(1).strip(), source, 0.98

    lines = [_clean_line(line) for line in text.splitlines()]
    lines = [line for line in lines if line][:16]
    for line in lines:
        leading = re.split(r"[|｜·•\s]", line, maxsplit=1)[0].strip()
        if _valid_name(leading):
            return leading, line, 0.9
        if _valid_name(line):
            return line, line, 0.88
    return "", "", 0.0


def calculate_formal_work_months(experiences: Any, today: date | None = None) -> int:
    if not isinstance(experiences, list):
        return 0
    current = today or date.today()
    intervals: list[tuple[int, int]] = []
    for item in experiences:
        if not isinstance(item, dict) or not _is_formal_work(item):
            continue
        start = _month_index(item.get("startDate"), current, end=False)
        end = _month_index(item.get("endDate"), current, end=True)
        if start is None or end is None or end < start:
            continue
        intervals.append((start, end))
    if not intervals:
        return 0

    intervals.sort()
    merged: list[list[int]] = []
    for start, end in intervals:
        if not merged or start > merged[-1][1] + 1:
            merged.append([start, end])
        else:
            merged[-1][1] = max(merged[-1][1], end)
    return sum(end - start + 1 for start, end in merged)


def _append_identity_evidence(data: dict[str, Any], name: str, source_text: str, confidence: float) -> None:
    evidences = list(data.get("evidences") or [])
    if any(isinstance(item, dict) and item.get("evidenceType") == "IDENTITY" for item in evidences):
        return
    evidences.append({
        "evidenceType": "IDENTITY",
        "title": name,
        "description": "简历姓名",
        "sourceText": source_text,
        "sourcePage": 0,
        "sourceStatus": "RESUME_EXPLICIT",
        "confidence": confidence,
        "startDate": "",
        "endDate": "",
        "skills": [],
        "useDepthTag": "",
        "responsibilityTag": "",
        "outcomeTag": "",
        "projectCompletenessTag": "",
        "complexityTag": "",
        "qualificationLevelTag": "",
        "verificationHint": "",
    })
    data["evidences"] = evidences


def _name_source(raw_text: str, name: str) -> str:
    if not name:
        return ""
    for line in (raw_text or "").splitlines()[:20]:
        cleaned = _clean_line(line)
        if name in cleaned:
            return cleaned
    return ""


def _valid_name(value: str) -> bool:
    name = _text(value).replace(" ", "")
    if not name or name in _NON_NAME_TEXT or not _PLAIN_CHINESE_NAME.fullmatch(name):
        return False
    return not any(keyword in name for keyword in _TITLE_KEYWORDS)


def _is_formal_work(item: dict[str, Any]) -> bool:
    nature = _text(item.get("experienceNature")).lower()
    if any(value in nature for value in ("实习", "校园", "志愿", "社团", "课程", "项目")):
        return False
    if any(value in nature for value in ("正式", "全职", "工作")):
        return True
    return not nature and bool(_text(item.get("companyName")) and _text(item.get("position")))


def _month_index(value: Any, today: date, end: bool) -> int | None:
    text = _text(value).lower().replace("年", "-").replace("月", "").replace("/", "-").replace(".", "-")
    text = re.sub(r"\s+", "", text)
    if text in _PRESENT_VALUES:
        return today.year * 12 + today.month - 1
    match = _DATE_PART.fullmatch(text)
    if not match:
        return None
    year = int(match.group(1))
    month = int(match.group(2) or (12 if end else 1))
    if year < 1950 or year > today.year + 1 or month < 1 or month > 12:
        return None
    return year * 12 + month - 1


def _clean_line(value: str) -> str:
    return re.sub(r"\s+", " ", str(value or "")).strip(" \t:-：")


def _text(value: Any) -> str:
    return "" if value is None else str(value).strip()


def _integer(value: Any) -> int:
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return 0
