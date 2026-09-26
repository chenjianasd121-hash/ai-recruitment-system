<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Award,
  BadgeCheck,
  BookOpen,
  BriefcaseBusiness,
  Check,
  CheckCircle2,
  CircleUserRound,
  FileSearch,
  FileText,
  FolderKanban,
  GraduationCap,
  Languages,
  Link2,
  LoaderCircle,
  LogOut,
  MapPin,
  Plus,
  ScrollText,
  Sparkles,
  Trash2,
  UploadCloud
} from 'lucide-vue-next'
import { profileApi, type PersonalProfile } from '@/services/api/profileApi'
import { resumeApi, type ResumeDocument } from '@/services/api/resumeApi'
import { PARSE_POLL_TIMEOUT_MS as POLL_TIMEOUT_MS } from '@/config/timeouts'
import { notifyResumeUpdated } from '@/services/resumeEvents'
import { useAuthStore } from '@/stores/auth'
import type { ResumeExperience, ResumeProfile, ResumeSkill } from '@/types/resume'

type OnboardingMode = 'choice' | 'upload' | 'manual' | 'review'

interface EducationForm {
  id: number
  schoolName: string
  educationLevel: string
  major: string
  startDate: string
  endDate: string
  description: string
}

interface ExperienceForm {
  id: number
  experienceNature: string
  companyName: string
  position: string
  startDate: string
  endDate: string
  description: string
}

interface ProjectForm {
  id: number
  projectName: string
  role: string
  startDate: string
  endDate: string
  technologiesText: string
  url: string
  description: string
}

interface CertificateForm {
  id: number
  certificateName: string
  issuer: string
  issueDate: string
  url: string
  description: string
}

interface AwardForm {
  id: number
  awardName: string
  issuer: string
  awardDate: string
  description: string
}

interface LanguageForm {
  id: number
  languageName: string
  proficiency: string
  description: string
}

interface PortfolioForm {
  id: number
  linkName: string
  url: string
  description: string
}

const PENDING_KEY = 'tg_personal_onboarding_pending'
const COMPLETED_PREFIX = 'tg_personal_onboarding_completed_'
const POLL_INTERVAL_MS = 1500
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PHONE_PATTERN = /^1[3-9]\d{9}$/
const NAME_PATTERN = /^[\u4e00-\u9fa5A-Za-z0-9·\-\s]{2,30}$/
const CITY_PATTERN = /^[\u4e00-\u9fa5A-Za-z·\-\s]{2,30}$/
const ROLE_PATTERN = /^[\u4e00-\u9fa5A-Za-z0-9·+#/\-\s]{2,50}$/

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const open = ref(false)
const mode = ref<OnboardingMode>('choice')
const manualStep = ref(0)
const error = ref('')
const saving = ref(false)
const uploading = ref(false)
const parsing = ref(false)
const recognizingSkills = ref(false)
const parseProgress = ref(0)
const parseMessage = ref('')
const skillRecognitionMessage = ref('')
const parsedResume = ref<ResumeProfile | null>(null)
const recognizedSkills = ref<ResumeSkill[]>([])
const fileInput = ref<HTMLInputElement | null>(null)
let entryId = 1
let parseRun = 0
let skillRecognitionRun = 0
let lastSkillDraftSignature = ''

const manualSteps = [
  { title: '先认识一下你', caption: '基本资料', icon: CircleUserRound },
  { title: '你期待怎样的机会', caption: '求职意向', icon: MapPin },
  { title: '你的教育背景', caption: '教育经历', icon: GraduationCap },
  { title: '你的工作与实践', caption: '工作经历', icon: BriefcaseBusiness },
  { title: '展示做过的项目', caption: '项目经历', icon: FolderKanban },
  { title: '补充你的职业亮点', caption: '技能与成果', icon: Sparkles }
]

const educationOptions = ['高中', '中专', '大专', '本科', '硕士', '博士', '其他']
const currentStatusOptions = ['在校生', '应届毕业生', '在职，考虑机会', '离职，可尽快到岗', '自由职业', '暂不透露']
const employmentTypeOptions = ['全职', '实习', '兼职', '远程', '均可']
const salaryOptions = ['面议', '3K 以下', '3-5K', '5-8K', '8-10K', '10-15K', '15-20K', '20-30K', '30-50K', '50K 以上']
const experienceNatureOptions = ['正式工作', '实习经历', '校园经历', '志愿经历', '社团/组织']
const languageLevelOptions = ['入门', '日常交流', '工作熟练', '专业水平', '母语']
const genderOptions = [
  { label: '男', value: '男' },
  { label: '女', value: '女' },
  { label: '不便透露', value: '不便透露' },
  { label: '暂不填写', value: '' }
]
const cityGroups = [
  { label: '热门城市', cities: ['北京', '上海', '广州', '深圳', '杭州', '成都', '武汉', '南京', '苏州', '西安'] },
  { label: '华北地区', cities: ['天津', '石家庄', '太原', '呼和浩特', '唐山', '保定'] },
  { label: '华东地区', cities: ['宁波', '无锡', '常州', '南通', '合肥', '济南', '青岛', '烟台', '福州', '厦门', '南昌'] },
  { label: '华南地区', cities: ['佛山', '东莞', '珠海', '惠州', '中山', '南宁', '海口', '香港', '澳门'] },
  { label: '华中地区', cities: ['长沙', '郑州', '洛阳', '宜昌', '襄阳'] },
  { label: '西南地区', cities: ['重庆', '昆明', '贵阳', '绵阳', '拉萨'] },
  { label: '西北地区', cities: ['兰州', '西宁', '银川', '乌鲁木齐'] },
  { label: '东北地区', cities: ['沈阳', '大连', '长春', '哈尔滨'] }
]
const knownCities = new Set(cityGroups.flatMap((group) => group.cities))
const inputClass = 'h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-primary focus:ring-2 focus:ring-primary/10'
const textareaClass = 'w-full rounded-lg border border-slate-200 bg-white px-3 py-2.5 text-sm text-slate-900 outline-none transition placeholder:text-slate-400 focus:border-primary focus:ring-2 focus:ring-primary/10'

const form = reactive({
  name: '',
  gender: '',
  age: '' as number | '',
  phone: '',
  email: '',
  currentCity: '',
  targetRole: '',
  targetCity: '',
  currentStatus: '',
  employmentType: '',
  expectedSalary: '',
  experienceYears: '' as number | '',
  experienceMonths: '' as number | '',
  profileSummary: '',
  educations: [] as EducationForm[],
  experiences: [] as ExperienceForm[],
  projects: [] as ProjectForm[],
  certificates: [] as CertificateForm[],
  awards: [] as AwardForm[],
  languages: [] as LanguageForm[],
  portfolios: [] as PortfolioForm[]
})

const currentManualStep = computed(() => manualSteps[manualStep.value])
const parsedSkills = computed(() => skillNames(recognizedSkills.value))
const currentStepHasData = computed(() => hasStepData(manualStep.value))
const primaryEducation = computed(() => form.educations.find(hasEducationContent))
const profileCompletion = computed(() => {
  let score = 0
  if (form.name.trim()) score += 6
  if (form.phone.trim()) score += 5
  if (form.email.trim()) score += 5
  if (form.currentCity.trim()) score += 4
  if (form.targetRole.trim()) score += 6
  if (form.targetCity.trim()) score += 4
  if (form.currentStatus || form.employmentType || form.expectedSalary.trim()) score += 5
  if (form.educations.some(hasEducationContent)) score += 12
  if (form.experienceYears !== '' || form.experienceMonths !== '' || form.experiences.some(hasWorkContent)) score += 12
  if (form.projects.some(hasProjectContent)) score += 12
  if (parsedSkills.value.length) score += 12
  if (form.profileSummary.trim()) score += 7
  if (form.certificates.some(hasCertificateContent) || form.awards.some(hasAwardContent)) score += 5
  if (form.languages.some(hasLanguageContent) || form.portfolios.some(hasPortfolioContent)) score += 5
  return Math.min(100, score)
})
const busy = computed(() => uploading.value || parsing.value)
const progressWidth = computed(() => `${Math.max(0, Math.min(100, parseProgress.value))}%`)
const dialogTitle = computed(() => {
  if (mode.value === 'choice') return '创建你的求职档案'
  if (mode.value === 'upload') return '用第一份简历快速建档'
  if (mode.value === 'review') return '个人信息已识别'
  return currentManualStep.value.title
})

watch(open, (value) => {
  document.body.style.overflow = value ? 'hidden' : ''
})

onMounted(async () => {
  seedAccountFields()
  const userId = String(auth.user?.userId || '')
  const pendingUserId = localStorage.getItem(PENDING_KEY)
  const completed = userId && localStorage.getItem(`${COMPLETED_PREFIX}${userId}`)
  const requested = route.query.onboarding === '1'
  const profile = await loadExistingProfile()
  const needsProfile = !profile?.resumeId
  if ((requested || pendingUserId === userId || needsProfile) && !completed) {
    open.value = true
  }
})

onBeforeUnmount(() => {
  parseRun += 1
  skillRecognitionRun += 1
  document.body.style.overflow = ''
})

function seedAccountFields() {
  const username = auth.user?.username?.trim() || ''
  const displayName = auth.user?.displayName?.trim() || ''
  form.name = displayName && displayName !== username ? displayName : ''
  form.phone = auth.user?.phone || ''
  form.email = auth.user?.email || ''
}

async function loadExistingProfile() {
  try {
    const profile = await profileApi.getPersonalProfile()
    applyProfile(profile)
    return profile
  } catch {
    // Registration data already gives the questionnaire a usable starting point.
    return null
  }
}

function applyProfile(profile: PersonalProfile) {
  form.name = profile.name || profile.displayName || form.name
  form.gender = profile.gender || form.gender
  form.age = profile.age ?? form.age
  form.phone = profile.phone || form.phone
  form.email = profile.email || form.email
  form.currentCity = profile.currentCity || form.currentCity
  form.targetRole = profile.targetRole || profile.expectedPosition || form.targetRole
  form.targetCity = profile.targetCity || profile.expectedCity || form.targetCity
  form.experienceYears = profile.experienceYears ?? profile.workYears ?? form.experienceYears
  form.experienceMonths = profile.experienceMonths ?? profile.workMonths ?? form.experienceMonths
  const skills = profile.skills?.length ? profile.skills : profile.competencies
  if (skills?.length) recognizedSkills.value = mergeSkillRecords(skills)
  replaceResumeEntries(profile.experiences || [], profile.educationLevel, profile.major)
}

function applyResume(resume: ResumeProfile) {
  parsedResume.value = resume
  form.name = resume.name || form.name
  form.gender = resume.gender || form.gender
  form.age = resume.age ?? form.age
  form.phone = resume.phone || form.phone
  form.email = resume.email || form.email
  form.currentCity = resume.currentCity || form.currentCity
  form.targetRole = resume.expectedPosition || resume.targetRole || form.targetRole
  form.targetCity = resume.expectedCity || resume.targetCity || form.targetCity
  form.experienceYears = resume.workYears ?? form.experienceYears
  form.experienceMonths = resume.workMonths ?? form.experienceMonths
  if (resume.skills?.length) recognizedSkills.value = mergeSkillRecords(resume.skills)
  replaceResumeEntries(resume.experiences || [], resume.educationLevel, resume.major)
}

function chooseUpload() {
  error.value = ''
  mode.value = 'upload'
}

function chooseManual() {
  error.value = ''
  manualStep.value = 0
  mode.value = 'manual'
}

function backToChoice() {
  if (busy.value) return
  error.value = ''
  mode.value = 'choice'
}

async function logoutToLogin() {
  parseRun += 1
  skillRecognitionRun += 1
  open.value = false
  auth.logout()
  await router.replace('/login')
}

function openFilePicker() {
  if (!busy.value) fileInput.value?.click()
}

async function handleFileInput(event: Event) {
  const input = event.target as HTMLInputElement
  await uploadAndParse(input.files?.[0])
  input.value = ''
}

async function handleDrop(event: DragEvent) {
  await uploadAndParse(event.dataTransfer?.files?.[0])
}

async function uploadAndParse(file?: File) {
  error.value = ''
  if (!file || busy.value) return
  if (!/\.(pdf|docx)$/i.test(file.name)) {
    error.value = '请选择 PDF 或 DOCX 格式的简历'
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    error.value = '简历文件不能超过 10MB'
    return
  }

  const run = ++parseRun
  uploading.value = true
  parseProgress.value = 8
  parseMessage.value = '正在上传简历'
  try {
    const uploaded = await resumeApi.uploadResume(file)
    if (run !== parseRun) return
    notifyResumeUpdated('UPLOADED')
    uploading.value = false
    parsing.value = true
    parseProgress.value = Math.max(18, Number(uploaded.parseProgress || 0))
    parseMessage.value = '正在启动 AI 解析'
    let document = await resumeApi.parseDocument(uploaded.documentId)
    notifyResumeUpdated('PARSING')
    document = await waitForParsedDocument(document, run)
    if (run !== parseRun) return
    const resume = await loadParsedResume(document)
    applyResume(resume)
    notifyResumeUpdated('PARSED')
    try {
      const profile = await profileApi.getPersonalProfile()
      applyProfile(profile)
      syncAuthProfile(profile)
    } catch {
      // The parsed resume remains available for review even if profile refresh fails.
    }
    parseProgress.value = 100
    parseMessage.value = '个人信息已识别并写入档案'
    mode.value = 'review'
  } catch (cause) {
    if (run === parseRun) {
      error.value = parseErrorMessage(cause)
      parseMessage.value = ''
    }
  } finally {
    if (run === parseRun) {
      uploading.value = false
      parsing.value = false
    }
  }
}

async function waitForParsedDocument(initial: ResumeDocument, run: number) {
  let current = initial
  const deadline = Date.now() + POLL_TIMEOUT_MS
  while (Date.now() < deadline) {
    if (run !== parseRun) throw new Error('解析已取消')
    const status = String(current.status || '').toUpperCase()
    parseProgress.value = Math.max(parseProgress.value, Number(current.parseProgress || 0))
    parseMessage.value = current.parseMessage || 'AI 正在提取个人信息与职业经历'
    if (status === 'PARSED') return current
    if (status === 'FAILED') {
      notifyResumeUpdated('FAILED')
      throw new Error(current.parseError || '简历解析失败，请稍后重试')
    }
    await sleep(POLL_INTERVAL_MS)
    current = await resumeApi.getDocumentStatus(current.documentId)
  }
  throw new Error('解析时间较长，请稍后到简历中心查看结果')
}

async function loadParsedResume(document: ResumeDocument) {
  const resumeId = document.generatedResumeId || document.resumeId
  if (resumeId) return resumeApi.getResume(resumeId)
  const resumes = await resumeApi.getMyResumes()
  const matched = resumes.find((item) => String(item.documentId) === String(document.documentId)) || resumes[0]
  if (!matched) throw new Error('解析已完成，但暂未读取到简历信息')
  return matched
}

function goBackStep() {
  error.value = ''
  if (manualStep.value === 0) {
    mode.value = 'choice'
    return
  }
  manualStep.value -= 1
}

async function goNextStep() {
  error.value = validateStep(manualStep.value)
  if (error.value) return
  if (manualStep.value < manualSteps.length - 1) {
    manualStep.value += 1
    if (manualStep.value === manualSteps.length - 1) void recognizeSkills()
    return
  }
  await saveManualProfile()
}

function validateStep(step: number) {
  if (step === 0) {
    if (form.name.trim() && !NAME_PATTERN.test(form.name.trim())) return '姓名需为 2-30 位有效字符，也可以暂不填写'
    const age = optionalNumber(form.age)
    if (age != null && (age < 16 || age > 80)) return '年龄需在 16-80 岁之间，也可以暂不填写'
    if (form.phone.trim() && !PHONE_PATTERN.test(form.phone.trim())) return '请填写有效的 11 位手机号'
    if (form.email.trim() && !EMAIL_PATTERN.test(form.email.trim())) return '请填写有效邮箱'
  }
  if (step === 1) {
    if (form.currentCity.trim() && !CITY_PATTERN.test(form.currentCity.trim())) return '请填写有效的当前城市'
    if (form.targetRole.trim() && !ROLE_PATTERN.test(form.targetRole.trim())) return '请填写有效的意向岗位，也可以暂不填写'
    if (form.targetCity.trim() && !CITY_PATTERN.test(form.targetCity.trim())) return '请填写有效的意向城市'
  }
  if (step === 2 && form.educations.some((item) => item.educationLevel && !educationOptions.includes(item.educationLevel))) {
    return '请选择有效的学历类型'
  }
  if (step === 3) {
    const years = optionalNumber(form.experienceYears)
    const months = optionalNumber(form.experienceMonths)
    if (years != null && (years < 0 || years > 50)) return '工作年限需在 0-50 年之间'
    if (months != null && (months < 0 || months > 11)) return '工作月份需在 0-11 个月之间'
  }
  if (step === 4) {
    const invalidProject = form.projects.find((item) => item.url.trim() && !isValidUrl(item.url))
    if (invalidProject) return '项目链接需以 http:// 或 https:// 开头'
  }
  if (step === 5) {
    const links = [...form.certificates.map((item) => item.url), ...form.portfolios.map((item) => item.url)]
    if (links.some((url) => url.trim() && !isValidUrl(url))) return '链接需以 http:// 或 https:// 开头'
  }
  return ''
}

async function saveManualProfile() {
  saving.value = true
  error.value = ''
  try {
    await recognizeSkills()
    const payload: Record<string, unknown> = {
      skills: recognizedSkills.value,
      experiences: serializeResumeEntries()
    }
    assignText(payload, 'name', form.name)
    assignText(payload, 'displayName', form.name)
    assignText(payload, 'gender', form.gender)
    assignNumber(payload, 'age', form.age)
    assignText(payload, 'phone', form.phone)
    assignText(payload, 'email', form.email)
    assignText(payload, 'currentCity', form.currentCity)
    assignText(payload, 'targetRole', form.targetRole)
    assignText(payload, 'targetCity', form.targetCity)
    assignNumber(payload, 'experienceYears', form.experienceYears)
    assignNumber(payload, 'experienceMonths', form.experienceMonths)
    assignText(payload, 'educationLevel', primaryEducation.value?.educationLevel || '')
    assignText(payload, 'major', primaryEducation.value?.major || '')

    const profile = await profileApi.updatePersonalProfile(payload)
    syncAuthProfile(profile)
    await completeOnboarding()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '资料保存失败，请稍后重试'
  } finally {
    saving.value = false
  }
}

function syncAuthProfile(profile: PersonalProfile) {
  auth.updateUserProfile({
    userId: profile.userId,
    username: profile.username,
    displayName: profile.displayName || profile.name || profile.username,
    phone: profile.phone,
    email: profile.email,
    userRole: profile.userRole,
    avatarUrl: profile.avatarUrl,
    status: profile.status,
    createdAt: profile.createdAt
  }, false)
  window.dispatchEvent(new CustomEvent('tg-profile-updated', { detail: auth.user }))
}

async function completeOnboarding() {
  const userId = String(auth.user?.userId || '')
  if (userId) localStorage.setItem(`${COMPLETED_PREFIX}${userId}`, new Date().toISOString())
  localStorage.removeItem(PENDING_KEY)
  open.value = false
  const query = { ...route.query }
  delete query.onboarding
  await router.replace({ path: route.path, query })
}

function addEducation() {
  form.educations.push({ id: entryId++, schoolName: '', educationLevel: '', major: '', startDate: '', endDate: '', description: '' })
}

function addExperience() {
  form.experiences.push({ id: entryId++, experienceNature: '', companyName: '', position: '', startDate: '', endDate: '', description: '' })
}

function addProject() {
  form.projects.push({ id: entryId++, projectName: '', role: '', startDate: '', endDate: '', technologiesText: '', url: '', description: '' })
}

function addCertificate() {
  form.certificates.push({ id: entryId++, certificateName: '', issuer: '', issueDate: '', url: '', description: '' })
}

function addAward() {
  form.awards.push({ id: entryId++, awardName: '', issuer: '', awardDate: '', description: '' })
}

function addLanguage() {
  form.languages.push({ id: entryId++, languageName: '', proficiency: '', description: '' })
}

function addPortfolio() {
  form.portfolios.push({ id: entryId++, linkName: '', url: '', description: '' })
}

function removeEntry(items: Array<{ id: number }>, index: number) {
  items.splice(index, 1)
}

function replaceResumeEntries(entries: ResumeExperience[], educationLevel?: string, major?: string) {
  form.educations.splice(0)
  form.experiences.splice(0)
  form.projects.splice(0)
  form.certificates.splice(0)
  form.awards.splice(0)
  form.languages.splice(0)
  form.portfolios.splice(0)
  form.currentStatus = ''
  form.employmentType = ''
  form.expectedSalary = ''
  form.profileSummary = ''

  for (const item of entries) {
    const type = resumeEntryType(item)
    if (type === 'EDUCATION') {
      form.educations.push({
        id: entryId++,
        schoolName: item.schoolName || item.companyName || '',
        educationLevel: item.educationLevel || item.degree || '',
        major: item.major || '',
        startDate: item.startDate || '',
        endDate: item.endDate || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'PROJECT') {
      form.projects.push({
        id: entryId++,
        projectName: item.projectName || item.companyName || item.title || '',
        role: item.role || item.position || '',
        startDate: item.startDate || '',
        endDate: item.endDate || '',
        technologiesText: listText(item.technologies || item.technologyStack),
        url: item.url || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'CERTIFICATE') {
      form.certificates.push({
        id: entryId++,
        certificateName: item.certificateName || item.title || '',
        issuer: item.issuer || '',
        issueDate: item.issueDate || item.startDate || '',
        url: item.url || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'AWARD') {
      form.awards.push({
        id: entryId++,
        awardName: item.awardName || item.title || '',
        issuer: item.issuer || '',
        awardDate: item.awardDate || item.startDate || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'LANGUAGE') {
      form.languages.push({
        id: entryId++,
        languageName: item.languageName || item.title || '',
        proficiency: item.proficiency || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'PORTFOLIO') {
      form.portfolios.push({
        id: entryId++,
        linkName: item.linkName || item.title || '',
        url: item.url || '',
        description: entryDescription(item)
      })
      continue
    }
    if (type === 'SUMMARY') {
      form.profileSummary = item.summary || item.description || form.profileSummary
      continue
    }
    if (type === 'PREFERENCE') {
      form.currentStatus = item.currentStatus || form.currentStatus
      form.employmentType = item.employmentType || form.employmentType
      form.expectedSalary = item.expectedSalary || form.expectedSalary
      continue
    }
    form.experiences.push({
      id: entryId++,
      experienceNature: item.experienceNature || '',
      companyName: item.companyName || item.company || '',
      position: item.position || item.title || '',
      startDate: item.startDate || '',
      endDate: item.endDate || '',
      description: entryDescription(item)
    })
  }

  if (!form.educations.length && (educationLevel || major)) {
    form.educations.push({ id: entryId++, schoolName: '', educationLevel: educationLevel || '', major: major || '', startDate: '', endDate: '', description: '' })
  }
}

function serializeResumeEntries(): ResumeExperience[] {
  const entries: ResumeExperience[] = []
  if (form.currentStatus || form.employmentType || form.expectedSalary.trim()) {
    entries.push({
      experienceType: 'PREFERENCE',
      currentStatus: form.currentStatus,
      employmentType: form.employmentType,
      expectedSalary: form.expectedSalary.trim()
    })
  }
  entries.push(...form.educations.filter(hasEducationContent).map(({ id: _id, ...item }) => ({ experienceType: 'EDUCATION', ...item })))
  entries.push(...form.experiences.filter(hasWorkContent).map(({ id: _id, ...item }) => ({ experienceType: 'WORK', ...item })))
  entries.push(...form.projects.filter(hasProjectContent).map(({ id: _id, technologiesText, ...item }) => ({
    experienceType: 'PROJECT',
    ...item,
    technologies: splitSkills(technologiesText)
  })))
  entries.push(...form.certificates.filter(hasCertificateContent).map(({ id: _id, ...item }) => ({ experienceType: 'CERTIFICATE', ...item })))
  entries.push(...form.awards.filter(hasAwardContent).map(({ id: _id, ...item }) => ({ experienceType: 'AWARD', ...item })))
  entries.push(...form.languages.filter(hasLanguageContent).map(({ id: _id, ...item }) => ({ experienceType: 'LANGUAGE', ...item })))
  entries.push(...form.portfolios.filter(hasPortfolioContent).map(({ id: _id, ...item }) => ({ experienceType: 'PORTFOLIO', ...item })))
  if (form.profileSummary.trim()) entries.push({ experienceType: 'SUMMARY', summary: form.profileSummary.trim() })
  return entries
}

async function recognizeSkills(force = false) {
  const resumeText = buildManualResumeText()
  if (!force && resumeText === lastSkillDraftSignature) return

  const directSkills = collectDirectSkills()
  recognizedSkills.value = mergeSkillRecords(directSkills, recognizedSkills.value)
  if (!hasSkillEvidenceContent()) {
    skillRecognitionMessage.value = parsedSkills.value.length
      ? '已保留档案中已有的技能信息'
      : '填写项目技术栈、工作职责或相关课程后，将自动识别核心技能'
    lastSkillDraftSignature = resumeText
    return
  }

  const run = ++skillRecognitionRun
  recognizingSkills.value = true
  skillRecognitionMessage.value = ''
  try {
    const result = await profileApi.inferProfileSkills(resumeText)
    if (run !== skillRecognitionRun) return
    recognizedSkills.value = mergeSkillRecords(recognizedSkills.value, result.skills || [])
    skillRecognitionMessage.value = result.skills?.length
      ? '已根据教育、工作、项目和成果信息自动提炼'
      : '暂未识别到明确技能，项目技术栈仍会自动保留'
  } catch {
    if (run !== skillRecognitionRun) return
    skillRecognitionMessage.value = directSkills.length
      ? 'AI 识别暂不可用，已自动保留项目中填写的技术栈'
      : 'AI 识别暂不可用，不影响先完成建档'
  } finally {
    if (run === skillRecognitionRun) {
      recognizingSkills.value = false
      lastSkillDraftSignature = resumeText
    }
  }
}

function buildManualResumeText() {
  const lines = [
    '以下是用户手动填写的简历草稿。只提取有明确文字依据的职业技能，不要仅根据意向岗位补全未出现的技能。',
    form.name.trim() ? `姓名：${form.name.trim()}` : '',
    form.targetRole.trim() ? `意向岗位：${form.targetRole.trim()}` : '',
    form.currentCity.trim() ? `当前城市：${form.currentCity.trim()}` : '',
    form.targetCity.trim() ? `意向城市：${form.targetCity.trim()}` : '',
    form.profileSummary.trim() ? `职业摘要：${form.profileSummary.trim()}` : ''
  ].filter(Boolean)

  const duration = [
    form.experienceYears !== '' ? `${form.experienceYears}年` : '',
    form.experienceMonths !== '' ? `${form.experienceMonths}个月` : ''
  ].filter(Boolean).join('')
  if (duration) lines.push(`累计工作经验：${duration}`)

  appendResumeSection(lines, '教育经历', form.educations.filter(hasEducationContent).map((item) => [
    item.schoolName,
    item.educationLevel,
    item.major,
    item.description
  ].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '工作与实践经历', form.experiences.filter(hasWorkContent).map((item) => [
    item.experienceNature,
    item.companyName,
    item.position,
    item.description
  ].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '项目经历', form.projects.filter(hasProjectContent).map((item) => [
    item.projectName,
    item.role,
    item.technologiesText ? `技术栈：${item.technologiesText.trim()}` : '',
    item.description
  ].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '证书认证', form.certificates.filter(hasCertificateContent).map((item) => [item.certificateName, item.issuer, item.description].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '获奖荣誉', form.awards.filter(hasAwardContent).map((item) => [item.awardName, item.issuer, item.description].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '语言能力', form.languages.filter(hasLanguageContent).map((item) => [item.languageName, item.proficiency, item.description].map((value) => value.trim()).filter(Boolean).join('；')))
  appendResumeSection(lines, '作品与主页', form.portfolios.filter(hasPortfolioContent).map((item) => [item.linkName, item.url, item.description].map((value) => value.trim()).filter(Boolean).join('；')))
  return lines.join('\n')
}

function appendResumeSection(lines: string[], title: string, rows: string[]) {
  const content = rows.filter(Boolean)
  if (!content.length) return
  lines.push(`${title}：`)
  content.forEach((row, index) => lines.push(`${index + 1}. ${row}`))
}

function hasSkillEvidenceContent() {
  return Boolean(
    form.profileSummary.trim()
    || form.educations.some((item) => item.major.trim() || item.description.trim())
    || form.experiences.some((item) => item.position.trim() || item.description.trim())
    || form.projects.some((item) => item.role.trim() || item.technologiesText.trim() || item.description.trim())
    || form.certificates.some(hasCertificateContent)
    || form.awards.some(hasAwardContent)
    || form.languages.some(hasLanguageContent)
    || form.portfolios.some(hasPortfolioContent)
  )
}

function collectDirectSkills(): ResumeSkill[] {
  return form.projects.flatMap((project) => splitSkills(project.technologiesText).map((name) => ({
    name,
    skillName: name,
    skillType: '专业技能',
    level: 70,
    evidence: project.projectName.trim() ? `项目「${project.projectName.trim()}」技术栈` : '项目技术栈'
  })))
}

function mergeSkillRecords(...groups: Array<Array<string | ResumeSkill>>): ResumeSkill[] {
  const merged = new Map<string, ResumeSkill>()
  for (const group of groups) {
    for (const skill of group) {
      const record: ResumeSkill = typeof skill === 'string' ? { name: skill, skillName: skill } : skill
      const name = (record.skillName || record.name || '').trim()
      if (!name) continue
      const key = name.toLowerCase()
      merged.set(key, {
        ...merged.get(key),
        ...record,
        name,
        skillName: name,
        skillType: record.skillType || merged.get(key)?.skillType || '专业技能',
        level: record.level ?? merged.get(key)?.level ?? 70
      })
    }
  }
  return Array.from(merged.values()).slice(0, 20)
}

function resumeEntryType(item: ResumeExperience) {
  const explicit = String(item.experienceType || item.type || '').trim().toUpperCase()
  if (explicit) return explicit
  if (item.schoolName || item.educationLevel || item.degree) return 'EDUCATION'
  if (item.projectName) return 'PROJECT'
  if (item.certificateName) return 'CERTIFICATE'
  if (item.awardName) return 'AWARD'
  if (item.languageName) return 'LANGUAGE'
  if (item.linkName || item.url && !item.companyName) return 'PORTFOLIO'
  if (item.summary) return 'SUMMARY'
  if (item.currentStatus || item.employmentType || item.expectedSalary) return 'PREFERENCE'
  return 'WORK'
}

function entryDescription(item: ResumeExperience) {
  return item.description || item.points?.join('\n') || ''
}

function listText(value: unknown) {
  if (Array.isArray(value)) return value.map(String).filter(Boolean).join('，')
  return typeof value === 'string' ? value : ''
}

function hasEducationContent(item: EducationForm) {
  return Boolean(item.schoolName.trim() || item.educationLevel || item.major.trim() || item.startDate || item.endDate || item.description.trim())
}

function hasWorkContent(item: ExperienceForm) {
  return Boolean(item.experienceNature || item.companyName.trim() || item.position.trim() || item.startDate || item.endDate || item.description.trim())
}

function hasProjectContent(item: ProjectForm) {
  return Boolean(item.projectName.trim() || item.role.trim() || item.startDate || item.endDate || item.technologiesText.trim() || item.url.trim() || item.description.trim())
}

function hasCertificateContent(item: CertificateForm) {
  return Boolean(item.certificateName.trim() || item.issuer.trim() || item.issueDate || item.url.trim() || item.description.trim())
}

function hasAwardContent(item: AwardForm) {
  return Boolean(item.awardName.trim() || item.issuer.trim() || item.awardDate || item.description.trim())
}

function hasLanguageContent(item: LanguageForm) {
  return Boolean(item.languageName.trim() || item.proficiency || item.description.trim())
}

function hasPortfolioContent(item: PortfolioForm) {
  return Boolean(item.linkName.trim() || item.url.trim() || item.description.trim())
}

function hasStepData(step: number) {
  if (step === 0) return Boolean(form.name || form.gender || form.age !== '' || form.phone || form.email)
  if (step === 1) return Boolean(form.targetRole || form.currentCity || form.targetCity || form.currentStatus || form.employmentType || form.expectedSalary)
  if (step === 2) return form.educations.some(hasEducationContent)
  if (step === 3) return form.experienceYears !== '' || form.experienceMonths !== '' || form.experiences.some(hasWorkContent)
  if (step === 4) return form.projects.some(hasProjectContent)
  return Boolean(form.profileSummary || parsedSkills.value.length || form.certificates.some(hasCertificateContent) || form.awards.some(hasAwardContent) || form.languages.some(hasLanguageContent) || form.portfolios.some(hasPortfolioContent))
}

function assignText(payload: Record<string, unknown>, key: string, value: string) {
  const text = value.trim()
  if (text) payload[key] = text
}

function assignNumber(payload: Record<string, unknown>, key: string, value: number | '') {
  const number = optionalNumber(value)
  if (number != null) payload[key] = number
}

function isValidUrl(value: string) {
  try {
    const url = new URL(value.trim())
    return url.protocol === 'http:' || url.protocol === 'https:'
  } catch {
    return false
  }
}

function skillNames(skills: Array<string | ResumeSkill>) {
  return Array.from(new Set(skills
    .map((skill) => typeof skill === 'string' ? skill : skill.skillName || skill.name || '')
    .map((skill) => skill.trim())
    .filter(Boolean)))
}

function splitSkills(value: string) {
  return Array.from(new Set(value.split(/[，,、\n]+/).map((item) => item.trim()).filter(Boolean)))
}

function isCustomCity(city: string) {
  return Boolean(city) && !knownCities.has(city) && city !== '不限城市'
}

function optionalNumber(value: number | '') {
  if (value === '' || value == null) return null
  const number = Number(value)
  return Number.isFinite(number) ? number : null
}

function parseErrorMessage(cause: unknown) {
  const message = cause instanceof Error ? cause.message : ''
  if (message.includes('解析时间较长')) return message
  if (message.includes('格式')) return message
  if (message.includes('10MB')) return message
  if (message.includes('授权')) return '简历解析授权未开启，请改用问卷填写或前往个人中心开启'
  return message || '简历解析失败，请稍后重试'
}

function sleep(ms: number) {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="fixed inset-0 z-[70] flex items-center justify-center bg-slate-950/55 p-3 backdrop-blur-sm sm:p-6">
      <section class="flex max-h-[92vh] w-full max-w-[920px] flex-col overflow-hidden rounded-lg border border-white/20 bg-white shadow-[0_24px_80px_rgba(15,23,42,0.32)]" role="dialog" aria-modal="true" :aria-label="dialogTitle">
        <header class="border-b border-slate-100 px-5 py-4 sm:px-7">
          <div class="flex flex-col items-start justify-between gap-4 sm:flex-row sm:gap-5">
            <div>
              <div class="mb-1 flex items-center gap-2 text-xs font-semibold text-primary">
                <Sparkles class="h-4 w-4" />
                首次建档
              </div>
              <h2 class="text-xl font-bold text-slate-950 sm:text-2xl">{{ dialogTitle }}</h2>
              <p v-if="mode === 'choice'" class="mt-1 text-sm text-slate-500">选择一种方式，建立用于岗位匹配的个人档案</p>
              <p v-else-if="mode === 'manual'" class="mt-1 text-sm text-slate-500">{{ currentManualStep.caption }} · 第 {{ manualStep + 1 }} / {{ manualSteps.length }} 步 · 全部选填</p>
              <p v-else-if="mode === 'review'" class="mt-1 text-sm text-slate-500">已根据简历生成个人资料、经历与能力信息</p>
            </div>
            <div class="flex w-full shrink-0 items-start justify-between gap-3 sm:w-auto sm:justify-end">
              <div v-if="mode === 'manual' || mode === 'review'" class="min-w-0 flex-1 sm:w-48 sm:flex-none">
                <div class="flex items-center justify-between gap-3 text-xs">
                  <span class="font-semibold text-slate-600">档案完善度</span>
                  <span class="font-mono font-bold text-primary">{{ profileCompletion }}%</span>
                </div>
                <div class="mt-2 h-2 overflow-hidden rounded-full bg-slate-200">
                  <div class="h-full rounded-full bg-primary transition-all duration-300" :style="{ width: `${profileCompletion}%` }" />
                </div>
                <div v-if="mode === 'manual'" class="mt-3 hidden items-center justify-between gap-1 sm:flex">
                  <span v-for="(_, index) in manualSteps" :key="index" class="h-1.5 flex-1 rounded-full" :class="index <= manualStep ? 'bg-primary' : 'bg-slate-200'" />
                </div>
              </div>
              <button type="button" class="inline-flex h-9 shrink-0 items-center gap-2 rounded-lg border border-slate-200 px-3 text-sm font-semibold text-slate-600 transition hover:border-red-200 hover:bg-red-50 hover:text-red-600" title="退出当前账号并返回登录页" @click="logoutToLogin">
                <LogOut class="h-4 w-4" />退出登录
              </button>
            </div>
          </div>
        </header>

        <div class="custom-scrollbar flex-1 overflow-y-auto px-5 py-5 sm:px-7 sm:py-6">
          <div v-if="mode === 'choice'" class="grid gap-4 md:grid-cols-2">
            <button type="button" class="group min-h-[260px] rounded-lg border-2 border-slate-200 bg-white p-6 text-left transition hover:border-primary hover:bg-blue-50/40 focus:outline-none focus:ring-2 focus:ring-primary/20" @click="chooseUpload">
              <span class="mb-5 grid h-12 w-12 place-items-center rounded-lg bg-blue-50 text-primary transition group-hover:bg-primary group-hover:text-white">
                <FileSearch class="h-6 w-6" />
              </span>
              <span class="block text-lg font-bold text-slate-950">上传简历，智能识别</span>
              <span class="mt-2 block text-sm leading-6 text-slate-500">上传你的第一份简历，AI 将识别基础资料、教育、工作、项目、证书、获奖、语言和技能信息。</span>
              <span class="mt-6 inline-flex items-center gap-2 text-sm font-semibold text-primary">开始解析 <ArrowRight class="h-4 w-4" /></span>
            </button>

            <button type="button" class="group min-h-[260px] rounded-lg border-2 border-slate-200 bg-white p-6 text-left transition hover:border-emerald-500 hover:bg-emerald-50/40 focus:outline-none focus:ring-2 focus:ring-emerald-500/20" @click="chooseManual">
              <span class="mb-5 grid h-12 w-12 place-items-center rounded-lg bg-emerald-50 text-emerald-700 transition group-hover:bg-emerald-600 group-hover:text-white">
                <FileText class="h-6 w-6" />
              </span>
              <span class="block text-lg font-bold text-slate-950">自主建档，逐项完善</span>
              <span class="mt-2 block text-sm leading-6 text-slate-500">通过六个简洁步骤完善求职档案，可按需补充教育、工作、项目与职业亮点。</span>
              <span class="mt-6 inline-flex items-center gap-2 text-sm font-semibold text-emerald-700">开始建档 <ArrowRight class="h-4 w-4" /></span>
            </button>
          </div>

          <div v-else-if="mode === 'upload'" class="mx-auto max-w-2xl">
            <button type="button" class="mb-5 inline-flex h-9 w-9 items-center justify-center rounded-lg text-slate-500 transition hover:bg-slate-100 hover:text-slate-900 disabled:opacity-50" title="返回选择建档方式" :disabled="busy" @click="backToChoice">
              <ArrowLeft class="h-5 w-5" />
            </button>

            <input ref="fileInput" class="hidden" type="file" accept=".pdf,.docx" @change="handleFileInput" />
            <button type="button" class="flex min-h-[250px] w-full flex-col items-center justify-center rounded-lg border-2 border-dashed border-slate-300 bg-slate-50 px-6 text-center transition hover:border-primary hover:bg-blue-50/50 disabled:cursor-wait" :disabled="busy" @click="openFilePicker" @dragover.prevent @drop.prevent="handleDrop">
              <span class="mb-4 grid h-14 w-14 place-items-center rounded-lg bg-white text-primary shadow-sm">
                <LoaderCircle v-if="busy" class="h-7 w-7 animate-spin" />
                <UploadCloud v-else class="h-7 w-7" />
              </span>
              <span class="text-base font-bold text-slate-950">{{ busy ? '正在处理你的简历' : '选择或拖入简历文件' }}</span>
              <span class="mt-2 text-sm text-slate-500">PDF、DOCX，最大 10MB</span>
            </button>

            <div v-if="busy || parseProgress" class="mt-5 rounded-lg border border-blue-100 bg-blue-50/60 p-4">
              <div class="flex items-center justify-between gap-4 text-sm">
                <span class="font-semibold text-slate-800">{{ parseMessage }}</span>
                <span class="font-mono text-xs font-semibold text-primary">{{ Math.round(parseProgress) }}%</span>
              </div>
              <div class="mt-3 h-2 overflow-hidden rounded-full bg-blue-100">
                <div class="h-full rounded-full bg-primary transition-all duration-500" :style="{ width: progressWidth }" />
              </div>
            </div>

            <p v-if="error" class="mt-4 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">{{ error }}</p>
            <div v-if="error" class="mt-4 flex justify-center">
              <button type="button" class="text-sm font-semibold text-primary hover:underline" @click="chooseManual">改用问卷填写</button>
            </div>
          </div>

          <form v-else-if="mode === 'manual'" class="mx-auto max-w-3xl" @submit.prevent="goNextStep">
            <div class="mb-5 flex items-center gap-2 rounded-lg border border-blue-100 bg-blue-50/60 px-3.5 py-2.5 text-xs text-slate-600">
              <component :is="currentManualStep.icon" class="h-4 w-4 shrink-0 text-primary" />
              本页内容均为选填，可直接进入下一步，稍后也能在个人中心继续完善。
            </div>

            <div v-if="manualStep === 0" class="grid gap-5 sm:grid-cols-2">
              <label class="space-y-1.5 sm:col-span-2">
                <span class="text-sm font-semibold text-slate-700">你的姓名 <span class="font-normal text-slate-400">选填</span></span>
                <input v-model.trim="form.name" :class="inputClass" autocomplete="name" placeholder="例如：陈晓明" />
              </label>
              <div class="space-y-1.5 sm:col-span-2">
                <span class="text-sm font-semibold text-slate-700">性别 <span class="font-normal text-slate-400">选填</span></span>
                <div class="grid grid-cols-2 rounded-lg border border-slate-200 bg-slate-50 p-1 sm:grid-cols-4">
                  <button v-for="option in genderOptions" :key="option.label" type="button" class="h-8 rounded-md text-sm font-medium transition" :class="form.gender === option.value ? 'bg-white text-primary shadow-sm' : 'text-slate-500 hover:text-slate-800'" @click="form.gender = option.value">{{ option.label }}</button>
                </div>
              </div>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">年龄 <span class="font-normal text-slate-400">选填</span></span>
                <input v-model.number="form.age" :class="inputClass" type="number" min="16" max="80" placeholder="例如：26" />
              </label>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">手机号 <span class="font-normal text-slate-400">选填</span></span>
                <input v-model.trim="form.phone" :class="inputClass" autocomplete="tel" placeholder="用于接收面试沟通" />
              </label>
              <label class="space-y-1.5 sm:col-span-2">
                <span class="text-sm font-semibold text-slate-700">邮箱 <span class="font-normal text-slate-400">选填</span></span>
                <input v-model.trim="form.email" :class="inputClass" type="email" autocomplete="email" placeholder="name@example.com" />
              </label>
            </div>

            <div v-else-if="manualStep === 1" class="grid gap-5 sm:grid-cols-2">
              <label class="space-y-1.5 sm:col-span-2">
                <span class="text-sm font-semibold text-slate-700">意向岗位 <span class="font-normal text-slate-400">选填</span></span>
                <input v-model.trim="form.targetRole" :class="inputClass" placeholder="例如：Java 后端开发工程师" />
              </label>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">目前所在城市 <span class="font-normal text-slate-400">选填</span></span>
                <select v-model="form.currentCity" :class="inputClass">
                  <option value="">暂不填写</option>
                  <option v-if="isCustomCity(form.currentCity)" :value="form.currentCity">{{ form.currentCity }}</option>
                  <optgroup v-for="group in cityGroups" :key="group.label" :label="group.label">
                    <option v-for="city in group.cities" :key="city" :value="city">{{ city }}</option>
                  </optgroup>
                </select>
              </label>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">意向工作城市 <span class="font-normal text-slate-400">选填</span></span>
                <select v-model="form.targetCity" :class="inputClass">
                  <option value="">暂不填写</option>
                  <option value="不限城市">不限城市</option>
                  <option v-if="isCustomCity(form.targetCity)" :value="form.targetCity">{{ form.targetCity }}</option>
                  <optgroup v-for="group in cityGroups" :key="group.label" :label="group.label">
                    <option v-for="city in group.cities" :key="city" :value="city">{{ city }}</option>
                  </optgroup>
                </select>
              </label>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">当前求职状态 <span class="font-normal text-slate-400">选填</span></span>
                <select v-model="form.currentStatus" :class="inputClass">
                  <option value="">暂不填写</option>
                  <option v-for="status in currentStatusOptions" :key="status" :value="status">{{ status }}</option>
                </select>
              </label>
              <label class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">期望工作性质 <span class="font-normal text-slate-400">选填</span></span>
                <select v-model="form.employmentType" :class="inputClass">
                  <option value="">暂不填写</option>
                  <option v-for="type in employmentTypeOptions" :key="type" :value="type">{{ type }}</option>
                </select>
              </label>
              <label class="space-y-1.5 sm:col-span-2">
                <span class="text-sm font-semibold text-slate-700">期望薪资 <span class="font-normal text-slate-400">选填</span></span>
                <select v-model="form.expectedSalary" :class="inputClass">
                  <option value="">暂不填写</option>
                  <option v-if="form.expectedSalary && !salaryOptions.includes(form.expectedSalary)" :value="form.expectedSalary">{{ form.expectedSalary }}</option>
                  <option v-for="salary in salaryOptions" :key="salary" :value="salary">{{ salary }}</option>
                </select>
              </label>
            </div>

            <div v-else-if="manualStep === 2" class="space-y-4">
              <div class="flex items-center justify-between gap-4">
                <div>
                  <h3 class="text-sm font-semibold text-slate-800">教育经历 <span class="font-normal text-slate-400">选填</span></h3>
                  <p class="mt-1 text-xs text-slate-500">可填写学校、学历、专业、在校成果或相关课程</p>
                </div>
                <button type="button" class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-slate-200 px-3 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addEducation"><Plus class="h-4 w-4" /> 添加教育经历</button>
              </div>
              <button v-if="!form.educations.length" type="button" class="flex min-h-32 w-full flex-col items-center justify-center rounded-lg border border-dashed border-slate-300 bg-slate-50 text-slate-500 transition hover:border-primary hover:bg-blue-50/40 hover:text-primary" @click="addEducation">
                <BookOpen class="mb-2 h-6 w-6" /><span class="text-sm font-semibold">添加一段教育经历</span>
              </button>
              <div v-for="(education, index) in form.educations" :key="education.id" class="rounded-lg border border-slate-200 p-4">
                <div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">教育经历 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 transition hover:bg-red-50 hover:text-red-600" title="删除教育经历" @click="removeEntry(form.educations, index)"><Trash2 class="h-4 w-4" /></button></div>
                <div class="grid gap-3 sm:grid-cols-2">
                  <input v-model.trim="education.schoolName" :class="inputClass" placeholder="学校名称（选填）" />
                  <select v-model="education.educationLevel" :class="inputClass"><option value="">学历（选填）</option><option v-for="level in educationOptions" :key="level" :value="level">{{ level }}</option></select>
                  <input v-model.trim="education.major" :class="inputClass" placeholder="专业名称（选填）" />
                  <div class="grid grid-cols-2 gap-3"><input v-model="education.startDate" :class="inputClass" type="month" aria-label="入学时间（选填）" /><input v-model="education.endDate" :class="inputClass" type="month" aria-label="毕业时间（选填）" /></div>
                  <textarea v-model.trim="education.description" :class="`${textareaClass} sm:col-span-2`" rows="3" placeholder="主修课程、在校荣誉、研究方向或成绩亮点（选填）" />
                </div>
              </div>
            </div>

            <div v-else-if="manualStep === 3" class="space-y-5">
              <div class="space-y-1.5">
                <span class="text-sm font-semibold text-slate-700">累计工作经验 <span class="font-normal text-slate-400">选填</span></span>
                <div class="grid grid-cols-2 gap-3">
                  <label class="relative"><input v-model.number="form.experienceYears" :class="`${inputClass} pr-10`" type="number" min="0" max="50" placeholder="年" /><span class="pointer-events-none absolute inset-y-0 right-3 flex items-center text-sm text-slate-400">年</span></label>
                  <label class="relative"><input v-model.number="form.experienceMonths" :class="`${inputClass} pr-10`" type="number" min="0" max="11" placeholder="月" /><span class="pointer-events-none absolute inset-y-0 right-3 flex items-center text-sm text-slate-400">月</span></label>
                </div>
              </div>
              <div class="flex items-center justify-between gap-4">
                <div><h3 class="text-sm font-semibold text-slate-800">工作与实践经历 <span class="font-normal text-slate-400">选填</span></h3><p class="mt-1 text-xs text-slate-500">正式工作、实习、校园、志愿或社团经历都可以填写</p></div>
                <button type="button" class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-slate-200 px-3 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addExperience"><Plus class="h-4 w-4" /> 添加经历</button>
              </div>
              <button v-if="!form.experiences.length" type="button" class="flex min-h-32 w-full flex-col items-center justify-center rounded-lg border border-dashed border-slate-300 bg-slate-50 text-slate-500 transition hover:border-primary hover:bg-blue-50/40 hover:text-primary" @click="addExperience"><BriefcaseBusiness class="mb-2 h-6 w-6" /><span class="text-sm font-semibold">添加一段工作或实践经历</span></button>
              <div v-for="(experience, index) in form.experiences" :key="experience.id" class="rounded-lg border border-slate-200 p-4">
                <div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">经历 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 transition hover:bg-red-50 hover:text-red-600" title="删除经历" @click="removeEntry(form.experiences, index)"><Trash2 class="h-4 w-4" /></button></div>
                <div class="grid gap-3 sm:grid-cols-2">
                  <select v-model="experience.experienceNature" :class="inputClass"><option value="">经历类型（选填）</option><option v-for="type in experienceNatureOptions" :key="type" :value="type">{{ type }}</option></select>
                  <input v-model.trim="experience.companyName" :class="inputClass" placeholder="公司、学校或组织名称（选填）" />
                  <input v-model.trim="experience.position" :class="inputClass" placeholder="职位或承担角色（选填）" />
                  <div class="grid grid-cols-2 gap-3"><input v-model="experience.startDate" :class="inputClass" type="month" aria-label="开始时间（选填）" /><input v-model="experience.endDate" :class="inputClass" type="month" aria-label="结束时间（选填）" /></div>
                  <textarea v-model.trim="experience.description" :class="`${textareaClass} sm:col-span-2`" rows="4" placeholder="描述职责、采取的行动和可量化成果，例如：负责 3 人小组，将交付周期缩短 20%（选填）" />
                </div>
              </div>
            </div>

            <div v-else-if="manualStep === 4" class="space-y-4">
              <div class="flex items-center justify-between gap-4">
                <div><h3 class="text-sm font-semibold text-slate-800">项目经历 <span class="font-normal text-slate-400">选填</span></h3><p class="mt-1 text-xs text-slate-500">课程、比赛、个人、开源或商业项目均可，重点写清角色、技术与成果</p></div>
                <button type="button" class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-slate-200 px-3 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addProject"><Plus class="h-4 w-4" /> 添加项目</button>
              </div>
              <button v-if="!form.projects.length" type="button" class="flex min-h-32 w-full flex-col items-center justify-center rounded-lg border border-dashed border-slate-300 bg-slate-50 text-slate-500 transition hover:border-primary hover:bg-blue-50/40 hover:text-primary" @click="addProject"><FolderKanban class="mb-2 h-6 w-6" /><span class="text-sm font-semibold">添加一个代表项目</span></button>
              <div v-for="(project, index) in form.projects" :key="project.id" class="rounded-lg border border-slate-200 p-4">
                <div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">项目 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 transition hover:bg-red-50 hover:text-red-600" title="删除项目" @click="removeEntry(form.projects, index)"><Trash2 class="h-4 w-4" /></button></div>
                <div class="grid gap-3 sm:grid-cols-2">
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">项目名称 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model.trim="project.projectName" :class="inputClass" placeholder="例如：智能人岗匹配系统" />
                  </label>
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">项目角色 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model.trim="project.role" :class="inputClass" placeholder="例如：核心开发 / 项目负责人" />
                  </label>
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">开始时间 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model="project.startDate" :class="inputClass" type="month" />
                  </label>
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">结束时间 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model="project.endDate" :class="inputClass" type="month" />
                  </label>
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">技术栈 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model.trim="project.technologiesText" :class="inputClass" placeholder="例如：Vue 3、Spring Boot、MySQL" />
                  </label>
                  <label class="space-y-1.5">
                    <span class="text-xs font-semibold text-slate-600">项目链接 <span class="font-normal text-slate-400">选填</span></span>
                    <input v-model.trim="project.url" :class="inputClass" type="url" placeholder="例如：https://github.com/..." />
                  </label>
                  <label class="space-y-1.5 sm:col-span-2">
                    <span class="text-xs font-semibold text-slate-600">项目描述 <span class="font-normal text-slate-400">选填</span></span>
                    <textarea v-model.trim="project.description" :class="textareaClass" rows="4" placeholder="说明项目背景、你的具体工作和量化成果，例如：将接口响应时间降低 35%" />
                  </label>
                </div>
              </div>
            </div>

            <div v-else class="space-y-6">
              <label class="block space-y-2"><span class="inline-flex items-center gap-2 text-sm font-semibold text-slate-700"><ScrollText class="h-4 w-4 text-primary" />职业摘要 / 自我评价 <span class="font-normal text-slate-400">选填</span></span><textarea v-model.trim="form.profileSummary" :class="textareaClass" rows="3" placeholder="用 2-4 句话概括你的方向、优势和代表成果（选填）" /></label>
              <div class="space-y-3">
                <div class="flex items-start justify-between gap-4">
                  <div>
                    <p class="inline-flex items-center gap-2 text-sm font-semibold text-slate-700"><Sparkles class="h-4 w-4 text-primary" />自动识别的核心技能</p>
                    <p class="mt-1 text-xs text-slate-500">根据前面填写的教育、工作、项目与成果信息生成</p>
                  </div>
                  <span v-if="recognizingSkills" class="inline-flex shrink-0 items-center gap-1.5 text-xs font-semibold text-primary"><LoaderCircle class="h-3.5 w-3.5 animate-spin" />识别中</span>
                </div>
                <div class="min-h-20 rounded-lg border border-blue-100 bg-blue-50/40 px-4 py-3">
                  <div v-if="recognizingSkills && !parsedSkills.length" class="flex min-h-12 items-center justify-center gap-2 text-sm text-slate-500"><LoaderCircle class="h-4 w-4 animate-spin text-primary" />正在分析简历内容</div>
                  <div v-else-if="parsedSkills.length" class="flex flex-wrap gap-2">
                    <span v-for="skill in parsedSkills" :key="skill" class="rounded-full border border-blue-100 bg-white px-3 py-1.5 text-xs font-semibold text-primary">{{ skill }}</span>
                  </div>
                  <p v-else class="flex min-h-12 items-center justify-center text-center text-sm text-slate-500">暂未识别到明确技能，可继续补充经历后再完成建档</p>
                </div>
                <p v-if="skillRecognitionMessage" class="text-xs text-slate-500">{{ skillRecognitionMessage }}</p>
              </div>

              <div>
                <h3 class="text-sm font-semibold text-slate-800">更多简历亮点 <span class="font-normal text-slate-400">选填</span></h3>
                <div class="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
                  <button type="button" class="flex h-11 items-center justify-center gap-2 rounded-lg border border-slate-200 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addCertificate"><BadgeCheck class="h-4 w-4" />证书认证</button>
                  <button type="button" class="flex h-11 items-center justify-center gap-2 rounded-lg border border-slate-200 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addAward"><Award class="h-4 w-4" />获奖荣誉</button>
                  <button type="button" class="flex h-11 items-center justify-center gap-2 rounded-lg border border-slate-200 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addLanguage"><Languages class="h-4 w-4" />语言能力</button>
                  <button type="button" class="flex h-11 items-center justify-center gap-2 rounded-lg border border-slate-200 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="addPortfolio"><Link2 class="h-4 w-4" />作品链接</button>
                </div>
              </div>

              <div v-for="(certificate, index) in form.certificates" :key="certificate.id" class="rounded-lg border border-slate-200 p-4"><div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">证书 / 认证 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 hover:bg-red-50 hover:text-red-600" title="删除证书" @click="removeEntry(form.certificates, index)"><Trash2 class="h-4 w-4" /></button></div><div class="grid gap-3 sm:grid-cols-2"><input v-model.trim="certificate.certificateName" :class="inputClass" placeholder="证书名称（选填）" /><input v-model.trim="certificate.issuer" :class="inputClass" placeholder="颁发机构（选填）" /><input v-model="certificate.issueDate" :class="inputClass" type="month" aria-label="取得时间（选填）" /><input v-model.trim="certificate.url" :class="inputClass" type="url" placeholder="证书链接（选填）" /><textarea v-model.trim="certificate.description" :class="`${textareaClass} sm:col-span-2`" rows="2" placeholder="等级、编号或补充说明（选填）" /></div></div>
              <div v-for="(award, index) in form.awards" :key="award.id" class="rounded-lg border border-slate-200 p-4"><div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">获奖 / 荣誉 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 hover:bg-red-50 hover:text-red-600" title="删除获奖" @click="removeEntry(form.awards, index)"><Trash2 class="h-4 w-4" /></button></div><div class="grid gap-3 sm:grid-cols-2"><input v-model.trim="award.awardName" :class="inputClass" placeholder="奖项或荣誉名称（选填）" /><input v-model.trim="award.issuer" :class="inputClass" placeholder="颁发机构或赛事名称（选填）" /><input v-model="award.awardDate" :class="inputClass" type="month" aria-label="获奖时间（选填）" /><textarea v-model.trim="award.description" :class="`${textareaClass} sm:col-span-2`" rows="2" placeholder="奖项级别、排名或获奖成果（选填）" /></div></div>
              <div v-for="(language, index) in form.languages" :key="language.id" class="rounded-lg border border-slate-200 p-4"><div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">语言能力 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 hover:bg-red-50 hover:text-red-600" title="删除语言" @click="removeEntry(form.languages, index)"><Trash2 class="h-4 w-4" /></button></div><div class="grid gap-3 sm:grid-cols-2"><input v-model.trim="language.languageName" :class="inputClass" placeholder="语言名称，例如：英语（选填）" /><select v-model="language.proficiency" :class="inputClass"><option value="">熟练程度（选填）</option><option v-for="level in languageLevelOptions" :key="level" :value="level">{{ level }}</option></select><input v-model.trim="language.description" :class="`${inputClass} sm:col-span-2`" placeholder="例如：CET-6、雅思 7.0（选填）" /></div></div>
              <div v-for="(portfolio, index) in form.portfolios" :key="portfolio.id" class="rounded-lg border border-slate-200 p-4"><div class="mb-3 flex items-center justify-between"><span class="text-sm font-bold text-slate-800">作品 / 主页 {{ index + 1 }}</span><button type="button" class="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 hover:bg-red-50 hover:text-red-600" title="删除链接" @click="removeEntry(form.portfolios, index)"><Trash2 class="h-4 w-4" /></button></div><div class="grid gap-3 sm:grid-cols-2"><input v-model.trim="portfolio.linkName" :class="inputClass" placeholder="名称，例如：GitHub / 作品集（选填）" /><input v-model.trim="portfolio.url" :class="inputClass" type="url" placeholder="https://...（选填）" /><input v-model.trim="portfolio.description" :class="`${inputClass} sm:col-span-2`" placeholder="链接内容说明（选填）" /></div></div>
            </div>

            <p v-if="error" class="mt-5 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">{{ error }}</p>

            <footer class="mt-7 flex items-center justify-between border-t border-slate-100 pt-5">
              <button type="button" class="inline-flex h-10 items-center gap-2 rounded-lg px-3 text-sm font-semibold text-slate-600 transition hover:bg-slate-100 hover:text-slate-900" @click="goBackStep">
                <ArrowLeft class="h-4 w-4" /> 返回
              </button>
              <button type="submit" class="inline-flex h-10 min-w-[128px] items-center justify-center gap-2 rounded-lg bg-primary px-5 text-sm font-semibold text-white transition hover:bg-primary-container disabled:cursor-wait disabled:opacity-70" :disabled="saving || recognizingSkills">
                <LoaderCircle v-if="saving || recognizingSkills" class="h-4 w-4 animate-spin" />
                <Check v-else-if="manualStep === manualSteps.length - 1" class="h-4 w-4" />
                <ArrowRight v-else class="h-4 w-4" />
                {{ recognizingSkills ? '正在识别技能' : saving ? '正在保存' : manualStep === manualSteps.length - 1 ? '完成建档' : currentStepHasData ? '下一步' : '跳过此步' }}
              </button>
            </footer>
          </form>

          <div v-else class="mx-auto max-w-3xl">
            <div class="mb-6 flex items-center gap-4 rounded-lg border border-emerald-200 bg-emerald-50 p-4">
              <span class="grid h-11 w-11 shrink-0 place-items-center rounded-lg bg-emerald-600 text-white"><CheckCircle2 class="h-6 w-6" /></span>
              <div>
                <p class="font-bold text-emerald-950">简历解析完成</p>
                <p class="mt-0.5 text-sm text-emerald-800">以下信息已自动填入个人档案，可在个人中心继续修改</p>
              </div>
            </div>

            <dl class="grid gap-x-8 gap-y-5 sm:grid-cols-2 lg:grid-cols-3">
              <div><dt class="text-xs font-semibold text-slate-400">姓名</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ form.name || '未识别' }}</dd></div>
              <div><dt class="text-xs font-semibold text-slate-400">联系方式</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ form.phone || form.email || '未识别' }}</dd></div>
              <div><dt class="text-xs font-semibold text-slate-400">当前城市</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ form.currentCity || '未识别' }}</dd></div>
              <div><dt class="text-xs font-semibold text-slate-400">意向岗位</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ form.targetRole || '未识别' }}</dd></div>
              <div><dt class="text-xs font-semibold text-slate-400">意向城市</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ form.targetCity || '未识别' }}</dd></div>
              <div><dt class="text-xs font-semibold text-slate-400">教育背景</dt><dd class="mt-1 text-sm font-bold text-slate-900">{{ [primaryEducation?.educationLevel, primaryEducation?.major].filter(Boolean).join(' · ') || '未识别' }}</dd></div>
            </dl>

            <div class="mt-6 grid gap-3 border-t border-slate-100 pt-5 sm:grid-cols-4">
              <div class="rounded-lg bg-slate-50 px-3 py-3"><p class="text-xs text-slate-500">教育经历</p><p class="mt-1 text-lg font-bold text-slate-900">{{ form.educations.length }}</p></div>
              <div class="rounded-lg bg-slate-50 px-3 py-3"><p class="text-xs text-slate-500">工作实践</p><p class="mt-1 text-lg font-bold text-slate-900">{{ form.experiences.length }}</p></div>
              <div class="rounded-lg bg-slate-50 px-3 py-3"><p class="text-xs text-slate-500">项目经历</p><p class="mt-1 text-lg font-bold text-slate-900">{{ form.projects.length }}</p></div>
              <div class="rounded-lg bg-slate-50 px-3 py-3"><p class="text-xs text-slate-500">证书与获奖</p><p class="mt-1 text-lg font-bold text-slate-900">{{ form.certificates.length + form.awards.length }}</p></div>
            </div>

            <div class="mt-5 border-t border-slate-100 pt-5">
              <p class="text-xs font-semibold text-slate-400">识别出的核心技能</p>
              <div class="mt-3 flex flex-wrap gap-2">
                <span v-for="skill in parsedSkills" :key="skill" class="rounded-full bg-blue-50 px-3 py-1.5 text-xs font-semibold text-primary">{{ skill }}</span>
                <span v-if="!parsedSkills.length" class="text-sm text-slate-500">暂未识别，可在个人中心补充</span>
              </div>
            </div>

            <div class="mt-7 flex flex-col-reverse gap-3 border-t border-slate-100 pt-5 sm:flex-row sm:justify-end">
              <button type="button" class="inline-flex h-10 items-center justify-center gap-2 rounded-lg border border-slate-200 px-4 text-sm font-semibold text-slate-700 transition hover:border-primary hover:text-primary" @click="chooseManual">
                <FileText class="h-4 w-4" /> 补充或修改
              </button>
              <button type="button" class="inline-flex h-10 items-center justify-center gap-2 rounded-lg bg-primary px-5 text-sm font-semibold text-white transition hover:bg-primary-container" @click="completeOnboarding">
                <Check class="h-4 w-4" /> 确认并进入系统
              </button>
            </div>
          </div>
        </div>
      </section>
    </div>
  </Teleport>
</template>
