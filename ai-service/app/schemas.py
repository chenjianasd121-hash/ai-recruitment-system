from typing import Any, Literal

from pydantic import BaseModel, Field


class ParseDocumentRequest(BaseModel):
    documentId: int
    documentType: Literal["RESUME", "JOB"]
    filePath: str
    fileName: str | None = None


class ParseTextRequest(BaseModel):
    documentType: Literal["RESUME", "JOB"]
    text: str


class CandidateInsightRequest(BaseModel):
    candidate: dict[str, Any] = Field(default_factory=dict)
    job: dict[str, Any] = Field(default_factory=dict)
    application: dict[str, Any] = Field(default_factory=dict)
    recentMessages: list[dict[str, Any]] = Field(default_factory=list)


class EnterpriseProfilePolishRequest(BaseModel):
    text: str
    profile: dict[str, Any] = Field(default_factory=dict)
    draftProfile: dict[str, Any] = Field(default_factory=dict)


class AdminReportRequest(BaseModel):
    reportType: Literal["operation", "graph"]
    context: dict[str, Any] = Field(default_factory=dict)


class RequirementInferenceRequest(BaseModel):
    requirementText: str
    canonicalTarget: str = ""
    category: Literal["SKILL", "PRACTICE", "QUALIFICATION"]
    requiredEvidenceType: str = ""
    evidences: list[dict[str, Any]] = Field(default_factory=list)


class RequirementInferenceData(BaseModel):
    supported: bool = False
    relationType: Literal["STRONG_IMPLICATION", "RELATED_CONTEXT", "WEAK_SIGNAL", "NONE"] = "NONE"
    confidence: float = Field(default=0, ge=0, le=1)
    explanation: str = ""
    sourceEvidenceIds: list[int] = Field(default_factory=list)
    inferredTarget: str = ""
    modelVersion: str = ""
    promptVersion: str = ""


class SkillData(BaseModel):
    skillName: str = ""
    skillType: str = ""
    level: int = Field(default=0, ge=0, le=100)
    weight: int = Field(default=0, ge=0, le=100)
    requiredLevel: int = Field(default=0, ge=0, le=100)
    evidence: str = ""


class ExperienceData(BaseModel):
    experienceNature: str = ""
    companyName: str = ""
    position: str = ""
    startDate: str = ""
    endDate: str = ""
    description: str = ""


class EducationData(BaseModel):
    schoolName: str = ""
    educationLevel: str = ""
    major: str = ""
    startDate: str = ""
    endDate: str = ""
    description: str = ""


class ProjectData(BaseModel):
    projectName: str = ""
    role: str = ""
    startDate: str = ""
    endDate: str = ""
    technologies: list[str] = Field(default_factory=list)
    url: str = ""
    description: str = ""


class CertificateData(BaseModel):
    certificateName: str = ""
    issuer: str = ""
    issueDate: str = ""
    url: str = ""
    description: str = ""


class AwardData(BaseModel):
    awardName: str = ""
    issuer: str = ""
    awardDate: str = ""
    description: str = ""


class LanguageData(BaseModel):
    languageName: str = ""
    proficiency: str = ""
    description: str = ""


class PortfolioData(BaseModel):
    linkName: str = ""
    url: str = ""
    description: str = ""


class EvidenceData(BaseModel):
    evidenceType: str = "SKILL_CLAIM"
    title: str = ""
    description: str = ""
    sourceText: str = ""
    sourcePage: int = 0
    sourceStatus: Literal[
        "RESUME_EXPLICIT", "AI_NORMALIZED", "AI_INFERRED", "MISSING", "USER_CONFIRMED", "ASSESSMENT_VERIFIED"
    ] = "RESUME_EXPLICIT"
    confidence: float = Field(default=0, ge=0, le=1)
    startDate: str = ""
    endDate: str = ""
    skills: list[str] = Field(default_factory=list)
    useDepthTag: str = ""
    responsibilityTag: str = ""
    outcomeTag: str = ""
    projectCompletenessTag: str = ""
    complexityTag: str = ""
    qualificationLevelTag: str = ""
    verificationHint: str = ""


class JobRequirementData(BaseModel):
    requirementText: str = ""
    category: Literal["SKILL", "PRACTICE", "EXPERIENCE", "EDUCATION", "CITY", "QUALIFICATION"] = "SKILL"
    suggestedImportance: Literal["HARD", "CORE", "NORMAL", "BONUS"] = "NORMAL"
    suggestedWeight: int = Field(default=0, ge=0, le=100)
    threshold: float = Field(default=60, ge=0, le=100)
    canonicalTarget: str = ""
    allowRelatedSkill: bool = True
    allowAiInference: bool = False
    requiredEvidenceType: str = ""
    sourceText: str = ""
    sourceStatus: Literal["JD_EXPLICIT", "AI_NORMALIZED", "AI_INFERRED", "MISSING", "ENTERPRISE_CONFIRMED"] = "JD_EXPLICIT"
    confidence: float = Field(default=0, ge=0, le=1)
    requiredMonths: int = Field(default=0, ge=0)


class ResumeData(BaseModel):
    name: str = ""
    gender: str = ""
    age: int = 0
    phone: str = ""
    email: str = ""
    currentCity: str = ""
    expectedCity: str = ""
    educationLevel: str = ""
    major: str = ""
    workYears: int = 0
    workMonths: int = 0
    workDurationSource: str = ""
    workDurationConfidence: float = Field(default=0, ge=0, le=1)
    expectedPosition: str = ""
    summary: str = ""
    skills: list[SkillData] = Field(default_factory=list)
    experiences: list[ExperienceData] = Field(default_factory=list)
    educations: list[EducationData] = Field(default_factory=list)
    projects: list[ProjectData] = Field(default_factory=list)
    certificates: list[CertificateData] = Field(default_factory=list)
    awards: list[AwardData] = Field(default_factory=list)
    languages: list[LanguageData] = Field(default_factory=list)
    portfolios: list[PortfolioData] = Field(default_factory=list)
    evidences: list[EvidenceData] = Field(default_factory=list)
    parserVersion: str = ""
    modelVersion: str = ""
    promptVersion: str = ""


class JobData(BaseModel):
    jobName: str = ""
    department: str = ""
    city: str = ""
    salaryMin: int = 0
    salaryMax: int = 0
    educationRequirement: str = ""
    workYearsRequirement: int = 0
    jobDescription: str = ""
    requirements: str = ""
    skills: list[SkillData] = Field(default_factory=list)
    jobRequirements: list[JobRequirementData] = Field(default_factory=list)
    parserVersion: str = ""
    modelVersion: str = ""
    promptVersion: str = ""


class ParseDocumentData(BaseModel):
    documentId: int
    documentType: str
    rawText: str = ""
    structuredData: dict[str, Any] = Field(default_factory=dict)
    confidence: float = 0
    warnings: list[str] = Field(default_factory=list)


class CandidateInsightData(BaseModel):
    summary: str = ""
    highlights: list[str] = Field(default_factory=list)
    risks: list[str] = Field(default_factory=list)
    questions: list[str] = Field(default_factory=list)
    suggestion: str = ""
    model: str = ""
    source: str = "qwen"


class EnterpriseProfilePolishData(BaseModel):
    enterpriseName: str = ""
    industry: str = ""
    city: str = ""
    scale: str = ""
    creditCode: str = ""
    contactName: str = ""
    contactPhone: str = ""
    contactEmail: str = ""
    brandStory: str = ""
    description: str = ""
    tags: list[str] = Field(default_factory=list)
    dnaScores: dict[str, Any] = Field(default_factory=dict)
    model: str = ""
    source: str = "qwen"


class ApiResponse(BaseModel):
    code: int
    message: str
    data: dict[str, Any] | ParseDocumentData | CandidateInsightData | EnterpriseProfilePolishData | RequirementInferenceData | None = None
