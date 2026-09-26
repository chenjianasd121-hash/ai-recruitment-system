import json
import re

import httpx

from app.config import Settings
from app.schemas import CandidateInsightData, EnterpriseProfilePolishData, JobData, RequirementInferenceData, ResumeData
from app.services.resume_postprocessor import normalize_resume_data


PARSER_VERSION = "person-job-matching-v2-parser-1"
RESUME_PROMPT_VERSION = "resume-evidence-v2.2.0"
JOB_PROMPT_VERSION = "job-requirement-v2.0.0"
REQUIREMENT_INFERENCE_PROMPT_VERSION = "requirement-inference-v2.0.0"

RESUME_PROMPT = """你是一个招聘系统中的简历结构化解析助手。

请从下面的简历文本中抽取结构化信息，并严格返回一个可被 json.loads 解析的 JSON 对象。
不要返回 Markdown。
不要解释。
不要输出多余文本。
不要省略字段。
字段名必须与示例完全一致。
无法识别的字段使用空字符串、0 或空数组。

字段要求：

{
  "name": "姓名",
  "gender": "男/女/空字符串",
  "age": 数字,
  "phone": "手机号",
  "email": "邮箱",
  "currentCity": "当前城市",
  "expectedCity": "期望城市",
  "educationLevel": "高中/中专/大专/本科/硕士/博士/其他/空字符串",
  "major": "专业",
  "workYears": 数字,
  "workMonths": 0到11之间的数字,
  "expectedPosition": "期望岗位",
  "summary": "2到4句职业摘要或自我评价，没有则为空字符串",
  "skills": [
    {
      "skillName": "技能名称",
      "skillType": "技能类别",
      "level": 0,
      "weight": 0,
      "requiredLevel": 0,
      "evidence": "从原文中找到的依据"
    }
  ],
  "experiences": [
    {
      "experienceNature": "正式工作/实习经历/校园经历/志愿经历/社团组织/空字符串",
      "companyName": "公司、学校或组织名称",
      "position": "职位或承担角色",
      "startDate": "YYYY-MM 或空字符串",
      "endDate": "YYYY-MM 或 至今 或 空字符串",
      "description": "职责、行动和可量化成果摘要"
    }
  ],
  "educations": [
    {
      "schoolName": "学校名称",
      "educationLevel": "高中/中专/大专/本科/硕士/博士/其他/空字符串",
      "major": "专业",
      "startDate": "YYYY-MM 或空字符串",
      "endDate": "YYYY-MM 或空字符串",
      "description": "主修课程、研究方向、成绩或在校荣誉"
    }
  ],
  "projects": [
    {
      "projectName": "项目名称",
      "role": "项目角色，例如项目经理、核心开发",
      "startDate": "YYYY-MM 或空字符串",
      "endDate": "YYYY-MM 或空字符串",
      "technologies": ["技术或工具"],
      "url": "项目、演示或仓库链接",
      "description": "项目背景、个人职责、解决的问题和量化成果"
    }
  ],
  "certificates": [
    {
      "certificateName": "证书或认证名称",
      "issuer": "颁发机构",
      "issueDate": "YYYY-MM 或空字符串",
      "url": "证书链接",
      "description": "等级、编号或补充说明"
    }
  ],
  "awards": [
    {
      "awardName": "奖项或荣誉名称",
      "issuer": "颁发机构或赛事名称",
      "awardDate": "YYYY-MM 或空字符串",
      "description": "奖项级别、排名或获奖成果"
    }
  ],
  "languages": [
    {
      "languageName": "语言名称",
      "proficiency": "熟练程度",
      "description": "等级考试或成绩"
    }
  ],
  "portfolios": [
    {
      "linkName": "GitHub、作品集、个人主页等名称",
      "url": "链接",
      "description": "链接内容说明"
    }
  ],
  "evidences": [
    {
      "evidenceType": "SKILL_CLAIM/COURSE/PROJECT/COMPETITION/AWARD/CERTIFICATE/PORTFOLIO/INTERNSHIP/WORK/EDUCATION/ASSESSMENT",
      "title": "证据标题",
      "description": "只整理原文中明确出现的行动、职责和成果",
      "sourceText": "能够在简历原文中定位的完整句子或片段",
      "sourcePage": 0,
      "sourceStatus": "RESUME_EXPLICIT/AI_NORMALIZED/AI_INFERRED/MISSING",
      "confidence": 0到1之间的小数,
      "startDate": "YYYY-MM 或空字符串",
      "endDate": "YYYY-MM、至今或空字符串",
      "skills": ["该证据明确支持的技能"],
      "useDepthTag": "MENTIONED/COURSE_USED/PROJECT_COMPLETED/INDEPENDENT_OPTIMIZED/LEAD_STANDARDIZED/空字符串",
      "responsibilityTag": "UNSPECIFIED/PARTICIPATED/PARTIAL_RESPONSIBLE/INDEPENDENT_MODULE/TECHNICAL_LEAD/空字符串",
      "outcomeTag": "NO_OUTCOME/COMPLETED/QUANTIFIED/PRODUCTION_VERIFIED/空字符串",
      "projectCompletenessTag": "IDEA_ONLY/PARTIAL_MODULE/RUNNABLE_COMPLETE/PRODUCTION_COMPLETE/空字符串",
      "complexityTag": "SIMPLE/STANDARD/COMPLEX/HIGH_COMPLEXITY/空字符串",
      "qualificationLevelTag": "GENERAL/SCHOOL/MUNICIPAL/PROVINCIAL/NATIONAL/INTERNATIONAL/空字符串",
      "verificationHint": "可验证链接、证书编号、量化指标或空字符串"
    }
  ]
}

抽取规则：
- name只填写简历中明确出现的候选人姓名，优先读取“姓名：”字段和简历顶部姓名，不要把“个人简历”、岗位名称或求职意向当作姓名。
- workYears和workMonths只作为初步汇总；必须优先完整提取每段正式工作经历的startDate、endDate和experienceNature，系统会根据日期重新计算工作时长。
- 不对候选人的个人能力做百分比评分或等级判断。skills 中的 level、weight、requiredLevel 仅为兼容字段，必须固定返回 0。
- AI 只负责识别技能名称、技能类别和原文依据；掌握程度不能由模型主观推断。
- evidence 必须来自原文，不要编造。
- evidences 是V2证据账本。每条证据必须保留sourceText；原文没有直接表达的内容只能标记AI_INFERRED，不能伪装成RESUME_EXPLICIT。
- 项目证据应分别标记完整度、复杂度、个人职责和成果；证书或奖项证据应标记可从原文确认的级别，无法确认时留空。
- 技能列表、自我评价、课程、项目、比赛、奖项、证书、作品、实习、正式工作和教育经历都可以形成证据。
- 不要在evidences中输出最终技能分或岗位匹配分，只输出事实、标签、来源和置信度。
- 工作、教育、项目、证书、获奖、语言和作品必须按对应数组分类，不要重复写入。
- 项目经历要尽量提取候选人的角色、技术栈和量化成果；项目经理、负责人等角色不得遗漏。
- 无法识别的数组必须返回空数组，无法识别的字符串返回空字符串。

简历文本如下：

{document_text}"""

JOB_PROMPT = """你是一个招聘系统中的岗位 JD 结构化解析助手。

请从下面的岗位文本中抽取结构化信息，并严格返回一个可被 json.loads 解析的 JSON 对象。
不要返回 Markdown。
不要解释。
不要输出多余文本。
不要省略字段。
字段名必须与示例完全一致。
无法识别的字段使用空字符串、0 或空数组。

字段要求：

{
  "jobName": "岗位名称",
  "department": "部门",
  "city": "工作城市",
  "salaryMin": 最低月薪，单位元，无法识别填0,
  "salaryMax": 最高月薪，单位元，无法识别填0,
  "educationRequirement": "高中/大专/本科/硕士/博士/空字符串",
  "workYearsRequirement": 最低工作年限，数字,
  "jobDescription": "岗位职责摘要",
  "requirements": "任职要求摘要",
  "skills": [
    {
      "skillName": "技能名称",
      "skillType": "技能类别",
      "level": 0,
      "weight": 0到100之间的技能权重,
      "requiredLevel": 0到100之间的要求等级,
      "evidence": "从原文中找到的依据"
    }
  ],
  "jobRequirements": [
    {
      "requirementText": "拆解后的一条可验证原子要求",
      "category": "SKILL/PRACTICE/EXPERIENCE/EDUCATION/CITY/QUALIFICATION",
      "suggestedImportance": "HARD/CORE/NORMAL/BONUS",
      "suggestedWeight": 0到100之间的维度内部建议权重,
      "threshold": 0到100之间的最低满足度建议,
      "canonicalTarget": "使用中文或行业通用技术名的标准目标；学历写大专及以上/本科及以上，城市写广州/佛山/深圳，技能写Java/Spring Boot/Vue等，不要翻译成英文长词组",
      "allowRelatedSkill": true或false,
      "allowAiInference": true或false,
      "requiredEvidenceType": "期望的证据类型或空字符串",
      "sourceText": "JD原文中对应的完整句子或片段",
      "sourceStatus": "JD_EXPLICIT/AI_NORMALIZED/AI_INFERRED/MISSING",
      "confidence": 0到1之间的小数,
      "requiredMonths": 工作或实习月数要求，没有则为0
    }
  ]
}

权重规则：
- 核心必备技能 weight 取 25-35。
- 重要技能 weight 取 15-25。
- 加分项技能 weight 取 5-15。
- requiredLevel 表示岗位要求熟练度，范围 0-100。
- evidence 必须来自原文，不要编造。
- jobRequirements 是V2岗位原子要求，AI只给建议，不能标记为企业已确认。
- 学历、城市、证书等是否为HARD只能作为建议，企业确认前sourceStatus不得写ENTERPRISE_CONFIRMED。
- 同一维度内普通评分要求的suggestedWeight尽量合计100；HARD不占普通权重，BONUS单独配置。
- 不要输出最终人岗匹配分。

岗位文本如下：

{document_text}"""

INSIGHT_PROMPT = """你是企业招聘场景中的 AI 候选人洞察助手。

请只根据输入 JSON 中的候选人资料、岗位信息、投递状态和最近消息生成辅助洞察，不要编造不存在的经历、证书、薪资或评价。
洞察只用于 HR 参考，不要直接做录用/淘汰决定，不要输出候选人的手机号、邮箱等联系方式。

请严格返回一个可被 json.loads 解析的 JSON 对象，不要返回 Markdown，不要解释，不要输出多余文本。
字段名必须与下面示例完全一致：

{
  "summary": "一句话总结候选人与岗位的匹配情况，60字以内",
  "highlights": ["优势1", "优势2", "优势3"],
  "risks": ["需要确认的风险点1", "需要确认的风险点2"],
  "questions": ["建议HR追问的问题1", "建议HR追问的问题2"],
  "suggestion": "下一步沟通建议，80字以内"
}

如果信息不足，请在对应字段中写明“资料不足，建议人工确认”。

输入 JSON：
{context_json}"""

ENTERPRISE_PROFILE_PROMPT = """你是招聘平台企业端的雇主品牌故事润色和企业资料识别助手。

请根据“用户输入文本”“当前企业资料”“当前表单草稿”完成两件事：
1. 生成一段更适合展示给候选人的雇主品牌故事。
2. 从文本或资料中识别企业基础字段，并推断组织基因图谱。

请严格返回一个可被 json.loads 解析的 JSON 对象，不要返回 Markdown，不要解释，不要输出多余文本。
字段名必须与下面示例完全一致，无法识别的字符串字段返回空字符串，数组返回空数组。

字段要求：

{
  "enterpriseName": "企业名称",
  "industry": "所属行业",
  "city": "所在城市",
  "scale": "企业规模，例如 100-499人",
  "creditCode": "统一社会信用代码",
  "contactName": "联系人",
  "contactPhone": "联系电话",
  "contactEmail": "联系邮箱",
  "brandStory": "润色后的雇主品牌故事，120到300字，中文，自然专业，避免空话套话",
  "description": "与 brandStory 相同",
  "tags": ["企业标签1", "企业标签2"],
  "dnaScores": {
    "radarScores": {
      "innovation": 0到100的整数,
      "techGeek": 0到100的整数,
      "agile": 0到100的整数,
      "pressure": 0到100的整数,
      "flat": 0到100的整数,
      "collaboration": 0到100的整数
    },
    "tags": ["组织特征标签1", "组织特征标签2"],
    "source": "qwen",
    "isMock": false
  }
}

规则：
- 企业名称、所属行业、所在城市、企业规模可以从用户输入、当前资料或表单草稿中提取。
- 统一社会信用代码、联系人、联系电话、联系邮箱必须有明确来源；如果文本和资料里都没有，不要编造。
- 雇主品牌故事可以综合当前资料和用户输入生成，但不要捏造融资、客户、奖项、规模、薪资福利等具体事实。
- 组织基因图谱是根据资料做的辅助画像，可以合理给出分数，但不要在文案中宣称没有依据的事实。
- tags 控制在 3 到 8 个，dnaScores.tags 控制在 3 到 6 个。

用户输入文本：
{input_text}

当前企业资料 JSON：
{profile_json}

当前表单草稿 JSON：
{draft_profile_json}"""

ADMIN_REPORT_PROMPT = """你是智能招聘平台的运营分析师，正在为平台管理员生成看板报告。

请只根据输入 JSON 里的真实统计数据生成中文报告，不要编造不存在的业务事实、公司背景、模型指标或外部数据。
报告用于管理后台弹窗展示，要求清晰、专业、可执行。

报告类型：
{report_type_label}

请严格返回一个可被 json.loads 解析的 JSON 对象，不要返回 Markdown，不要解释，不要输出多余文本。
字段名必须与下面示例完全一致：

{
  "title": "报告标题",
  "summary": "100字以内的总体结论",
  "highlights": ["关键发现1", "关键发现2", "关键发现3"],
  "content": "完整报告正文，使用中文分段；可以包含一、二、三等小标题；不要使用 Markdown 表格",
  "recommendations": ["建议1", "建议2", "建议3"]
}

写作要求：
- 平台运营报告重点覆盖用户规模、企业入驻、文档解析、匹配调用、服务健康、近期动态和风险点。
- 能力图谱实体报告重点覆盖热门技能、技能/人才/项目节点关系、简历画像数量、服务健康和图谱建设建议。
- 如果某类数据为空，要明确写“当前样本不足”，并给出下一步采集或治理建议。
- 建议必须和输入数据直接相关，避免空泛口号。

输入 JSON：
{context_json}"""

REQUIREMENT_INFERENCE_PROMPT = """你是人岗匹配系统中的保守证据关联助手。

输入包含一条岗位要求和候选人已经从简历原文提取出的证据。只有在原文证据能够合理支持岗位要求、但没有直接写出标准目标时，才允许建立有限推断关系。

严格返回JSON对象，不要返回Markdown或解释性前缀：
{
  "supported": true或false,
  "relationType": "STRONG_IMPLICATION/RELATED_CONTEXT/WEAK_SIGNAL/NONE",
  "confidence": 0到1,
  "explanation": "说明哪些原文行为支持什么有限结论，不得扩展为明确掌握",
  "sourceEvidenceIds": [只能填写输入中存在的evidenceId],
  "inferredTarget": "被有限支持的岗位目标"
}

约束：
- 不得使用输入证据之外的事实，不得补写候选人没有声明的公司、项目、技术或成果。
- “做过缓存、TTL、热点数据治理”可以有限支持缓存能力，但不能直接写成候选人明确掌握Redis。
- 只有技能名称相似、岗位上下文相近或行为结果具有明确关联时才能supported=true。
- 证据只是宽泛背景、没有具体行动，或必须依赖猜测时返回supported=false。
- sourceEvidenceIds必须是最小必要集合，最多3个。
- 不输出匹配分，最终上限由规则引擎决定。

输入JSON：
{context_json}"""


def parse_structured_data(document_type: str, text: str, settings: Settings) -> tuple[dict, float, list[str]]:
    if not settings.api_key:
        raise ValueError("未配置 DASHSCOPE_API_KEY，无法调用 AI 解析服务")
    data = _qwen_data(document_type, text, settings)
    if document_type == "RESUME":
        data, warnings = normalize_resume_data(data, text)
        data = ResumeData.model_validate(data).model_dump()
        return data, 0.92, warnings
    return data, 0.92, []


def generate_candidate_insight(context: dict, settings: Settings) -> dict:
    if not settings.api_key:
        raise ValueError("未配置 DASHSCOPE_API_KEY，无法调用 AI 洞察服务")
    context_json = json.dumps(context, ensure_ascii=False, default=str)[:12000]
    content, model = _generate_text(INSIGHT_PROMPT.replace("{context_json}", context_json), settings)
    parsed = _loads_json(content)
    data = CandidateInsightData.model_validate({
        **parsed,
        "model": model,
        "source": "qwen",
    })
    return data.model_dump()


def polish_enterprise_profile(text: str, profile: dict, draft_profile: dict, settings: Settings) -> dict:
    if not settings.api_key:
        raise ValueError("未配置 DASHSCOPE_API_KEY，无法调用 AI 企业资料润色服务")
    prompt = ENTERPRISE_PROFILE_PROMPT \
        .replace("{input_text}", text[:12000]) \
        .replace("{profile_json}", json.dumps(profile or {}, ensure_ascii=False, default=str)[:6000]) \
        .replace("{draft_profile_json}", json.dumps(draft_profile or {}, ensure_ascii=False, default=str)[:6000])
    content, model = _generate_text(prompt, settings)
    parsed = _loads_json(content)
    normalized = _normalize_enterprise_profile(parsed)
    data = EnterpriseProfilePolishData.model_validate({
        **normalized,
        "model": model,
        "source": "qwen",
    })
    return data.model_dump()


def generate_admin_report(report_type: str, context: dict, settings: Settings) -> dict:
    if not settings.api_key:
        raise ValueError("未配置 DASHSCOPE_API_KEY，无法调用 AI 报告生成服务")
    report_type_label = "平台运营报告" if report_type == "operation" else "能力图谱实体报告"
    context_json = json.dumps(context or {}, ensure_ascii=False, default=str)[:16000]
    prompt = ADMIN_REPORT_PROMPT \
        .replace("{report_type_label}", report_type_label) \
        .replace("{context_json}", context_json)
    content, model = _generate_text(prompt, settings)
    parsed = _loads_json(content)
    return {
        "title": _text(parsed.get("title") or report_type_label),
        "summary": _text(parsed.get("summary")),
        "highlights": _string_list(parsed.get("highlights"))[:6],
        "content": _text(parsed.get("content") or content),
        "recommendations": _string_list(parsed.get("recommendations"))[:6],
        "model": model,
        "source": "qwen",
    }


def infer_requirement_evidence(context: dict, settings: Settings) -> dict:
    if not settings.api_key:
        raise ValueError("未配置 DASHSCOPE_API_KEY，无法调用 AI 推断服务")
    context_json = json.dumps(context or {}, ensure_ascii=False, default=str)[:14000]
    content, model = _generate_text(REQUIREMENT_INFERENCE_PROMPT.replace("{context_json}", context_json), settings)
    parsed = _loads_json(content)
    valid_ids = {
        int(item.get("evidenceId")) for item in context.get("evidences", [])
        if isinstance(item, dict) and str(item.get("evidenceId", "")).isdigit()
    }
    source_ids = [value for value in parsed.get("sourceEvidenceIds", []) if isinstance(value, int) and value in valid_ids][:3]
    supported = bool(parsed.get("supported")) and bool(source_ids)
    data = RequirementInferenceData.model_validate({
        **parsed,
        "supported": supported,
        "relationType": parsed.get("relationType") if supported else "NONE",
        "sourceEvidenceIds": source_ids,
        "modelVersion": model,
        "promptVersion": REQUIREMENT_INFERENCE_PROMPT_VERSION,
    })
    return data.model_dump()


def _qwen_data(document_type: str, text: str, settings: Settings) -> dict:
    prompt = RESUME_PROMPT if document_type == "RESUME" else JOB_PROMPT
    content, model = _generate_text(prompt.replace("{document_text}", text[:12000]), settings)
    parsed = _loads_json(content)
    if document_type == "RESUME":
        return ResumeData.model_validate({
            **parsed,
            "parserVersion": PARSER_VERSION,
            "modelVersion": model,
            "promptVersion": RESUME_PROMPT_VERSION,
        }).model_dump()
    return JobData.model_validate({
        **parsed,
        "parserVersion": PARSER_VERSION,
        "modelVersion": model,
        "promptVersion": JOB_PROMPT_VERSION,
    }).model_dump()


def _generate_text(prompt: str, settings: Settings) -> tuple[str, str]:
    endpoint = f"{settings.qwen_base_url.rstrip('/')}/chat/completions"
    errors: list[tuple[str, str]] = []
    for model in settings.chat_models:
        request_body = {
            "model": model,
            "messages": [{"role": "user", "content": prompt}],
            "temperature": 0,
            "max_tokens": settings.qwen_max_tokens,
            "response_format": {"type": "json_object"},
        }
        if model.lower().startswith("qwen"):
            request_body["enable_thinking"] = False

        try:
            response = httpx.post(
                endpoint,
                headers={
                    "Authorization": f"Bearer {settings.api_key}",
                    "Content-Type": "application/json",
                },
                json=request_body,
                timeout=settings.qwen_request_timeout_seconds,
            )
        except httpx.TimeoutException:
            errors.append((model, "响应超时"))
            continue
        except httpx.HTTPError:
            errors.append((model, "网络请求失败"))
            continue

        if response.status_code < 200 or response.status_code >= 300:
            errors.append((model, _compatible_api_error(response, model)))
            if _should_try_fallback(response):
                continue
            raise ValueError(_all_models_error(errors))

        try:
            payload = response.json()
            content = payload["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError):
            errors.append((model, "返回格式异常"))
            continue
        if not isinstance(content, str) or not content.strip():
            errors.append((model, "未返回有效内容"))
            continue
        return content.strip(), model

    raise ValueError(_all_models_error(errors))


def _api_error_fields(response: httpx.Response) -> tuple[str, str]:
    try:
        payload = response.json()
    except ValueError:
        return "", ""
    if not isinstance(payload, dict):
        return "", ""
    error = payload.get("error")
    source = error if isinstance(error, dict) else payload
    return str(source.get("code") or "").strip(), str(source.get("message") or "").strip()


def _should_try_fallback(response: httpx.Response) -> bool:
    code, message = _api_error_fields(response)
    detail = f"{code} {message}".lower()
    if response.status_code == 401 or any(
        marker in detail
        for marker in ("invalidapikey", "invalid api key", "authentication", "unauthorized")
    ):
        return False
    fallback_error = any(
        marker in detail
        for marker in (
            "allocationquota",
            "free tier",
            "freetier",
            "quota",
            "insufficient",
            "rate limit",
            "ratelimit",
            "throttl",
            "model not found",
            "model_not_found",
            "model.notfound",
            "modelnotfound",
            "model does not exist",
            "model not exist",
            "model_not_exist",
            "model unavailable",
            "unsupported model",
        )
    )
    if fallback_error:
        return True
    if response.status_code == 403 or "forbidden" in detail:
        return False
    return response.status_code == 429 or response.status_code >= 500


def _all_models_error(errors: list[tuple[str, str]]) -> str:
    if not errors:
        return "AI 模型调用失败，未配置可用模型"
    attempts = "；".join(f"{model}：{detail}" for model, detail in errors)
    return f"AI 模型调用失败，已尝试 {attempts}"


def _compatible_api_error(response: httpx.Response, model: str) -> str:
    code, message = _api_error_fields(response)
    detail = message or code
    lowered = f"{code} {message}".lower()
    if response.status_code in {401, 403} or any(
        marker in lowered for marker in ("invalidapikey", "invalid api key", "authentication", "unauthorized")
    ):
        return "认证失败，请检查 DASHSCOPE_API_KEY"
    if any(marker in lowered for marker in ("allocationquota", "free tier", "freetier", "quota", "insufficient")):
        return "模型额度不足"
    if response.status_code == 429 or any(marker in lowered for marker in ("rate limit", "ratelimit", "throttl")):
        return "请求频率受限"
    if "model" in lowered and any(
        marker in lowered for marker in ("not found", "notfound", "not exist", "unavailable", "unsupported")
    ):
        return f"模型 {model} 不可用"
    return detail or f"调用失败（HTTP {response.status_code}）"


def _normalize_enterprise_profile(parsed: dict) -> dict:
    tags = _string_list(parsed.get("tags"))[:8]
    brand_story = _text(parsed.get("brandStory") or parsed.get("description") or parsed.get("story"))
    dna = parsed.get("dnaScores") if isinstance(parsed.get("dnaScores"), dict) else {}
    raw_scores = dna.get("radarScores") if isinstance(dna.get("radarScores"), dict) else parsed.get("radarScores")
    radar_scores = _radar_scores(raw_scores if isinstance(raw_scores, dict) else {})
    dna_tags = _string_list(dna.get("tags") if isinstance(dna, dict) else [])[:6]
    if not dna_tags:
        dna_tags = tags[:6]
    return {
        "enterpriseName": _text(parsed.get("enterpriseName") or parsed.get("name")),
        "industry": _text(parsed.get("industry")),
        "city": _text(parsed.get("city")),
        "scale": _text(parsed.get("scale")),
        "creditCode": _text(parsed.get("creditCode") or parsed.get("unifiedSocialCreditCode")),
        "contactName": _text(parsed.get("contactName")),
        "contactPhone": _text(parsed.get("contactPhone") or parsed.get("phone")),
        "contactEmail": _text(parsed.get("contactEmail") or parsed.get("email")),
        "brandStory": brand_story,
        "description": brand_story,
        "tags": tags,
        "dnaScores": {
            "radarScores": radar_scores,
            "tags": dna_tags,
            "source": "qwen",
            "isMock": False,
        },
    }


def _radar_scores(raw_scores: dict) -> dict[str, int]:
    keys = ["innovation", "techGeek", "agile", "pressure", "flat", "collaboration"]
    return {key: _score(raw_scores.get(key)) for key in keys}


def _score(value) -> int:
    try:
        number = int(round(float(value)))
    except (TypeError, ValueError):
        return 0
    return max(0, min(100, number))


def _string_list(value) -> list[str]:
    if value is None:
        return []
    items = value if isinstance(value, list) else re.split(r"[、,，\n]", str(value))
    result = []
    for item in items:
        if isinstance(item, dict):
            text = _text(item.get("name") or item.get("tag") or item.get("label"))
        else:
            text = _text(item)
        if text and text not in result:
            result.append(text)
    return result


def _text(value) -> str:
    return "" if value is None else str(value).strip()


def _loads_json(content: str) -> dict:
    cleaned = content.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    return json.loads(cleaned)
