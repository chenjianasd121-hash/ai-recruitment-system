from fastapi import APIRouter

from app.config import get_settings
from app.schemas import (
    AdminReportRequest,
    ApiResponse,
    CandidateInsightRequest,
    EnterpriseProfilePolishRequest,
    ParseDocumentData,
    ParseDocumentRequest,
    ParseTextRequest,
    RequirementInferenceRequest,
)
from app.services.extractor import DocumentParseError, extract_text
from app.services.qwen import (
    generate_admin_report,
    generate_candidate_insight,
    infer_requirement_evidence,
    parse_structured_data,
    polish_enterprise_profile,
)

router = APIRouter(prefix="/ai", tags=["ai"])


@router.post("/parse-document", response_model=ApiResponse)
def parse_document(request: ParseDocumentRequest) -> ApiResponse:
    settings = get_settings()
    try:
        raw_text = extract_text(request.filePath, settings.upload_root)
        if not raw_text.strip():
            raise DocumentParseError("文件不存在或文本为空")
        structured_data, confidence, warnings = parse_structured_data(request.documentType, raw_text, settings)
        return ApiResponse(
            code=200,
            message="success",
            data=ParseDocumentData(
                documentId=request.documentId,
                documentType=request.documentType,
                rawText=raw_text,
                structuredData=structured_data,
                confidence=confidence,
                warnings=warnings,
            ),
        )
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="文档解析失败",
            data={"documentId": request.documentId, "reason": str(exc)},
        )


@router.post("/parse-text", response_model=ApiResponse)
def parse_text(request: ParseTextRequest) -> ApiResponse:
    settings = get_settings()
    try:
        raw_text = request.text.strip()
        if not raw_text:
            raise DocumentParseError("文本为空")
        structured_data, confidence, warnings = parse_structured_data(request.documentType, raw_text, settings)
        return ApiResponse(
            code=200,
            message="success",
            data=ParseDocumentData(
                documentId=0,
                documentType=request.documentType,
                rawText=raw_text,
                structuredData=structured_data,
                confidence=confidence,
                warnings=warnings,
            ),
        )
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="文本解析失败",
            data={"documentId": 0, "reason": str(exc)},
        )


@router.post("/candidate-insight", response_model=ApiResponse)
def candidate_insight(request: CandidateInsightRequest) -> ApiResponse:
    settings = get_settings()
    try:
        insight = generate_candidate_insight(request.model_dump(), settings)
        return ApiResponse(code=200, message="success", data=insight)
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="候选人洞察生成失败",
            data={"reason": str(exc)},
        )


@router.post("/enterprise-profile-polish", response_model=ApiResponse)
def enterprise_profile_polish(request: EnterpriseProfilePolishRequest) -> ApiResponse:
    settings = get_settings()
    try:
        raw_text = request.text.strip()
        if not raw_text:
            raise DocumentParseError("文本为空")
        result = polish_enterprise_profile(raw_text, request.profile, request.draftProfile, settings)
        return ApiResponse(code=200, message="success", data=result)
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="企业资料润色失败",
            data={"reason": str(exc)},
        )


@router.post("/admin-report", response_model=ApiResponse)
def admin_report(request: AdminReportRequest) -> ApiResponse:
    settings = get_settings()
    try:
        result = generate_admin_report(request.reportType, request.context, settings)
        return ApiResponse(code=200, message="success", data=result)
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="管理员报告生成失败",
            data={"reason": str(exc)},
        )


@router.post("/infer-requirement-evidence", response_model=ApiResponse)
def requirement_evidence_inference(request: RequirementInferenceRequest) -> ApiResponse:
    settings = get_settings()
    try:
        result = infer_requirement_evidence(request.model_dump(), settings)
        return ApiResponse(code=200, message="success", data=result)
    except Exception as exc:
        return ApiResponse(
            code=1003,
            message="岗位要求证据推断失败",
            data={"reason": str(exc)},
        )
