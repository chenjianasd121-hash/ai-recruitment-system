export function isResumeRequiredError(error: unknown) {
  const candidate = error as { status?: number; message?: string }
  const message = String(candidate?.message || '')
  if (!message) return false
  return (
    message.includes('请先上传并解析简历')
    || message.includes('未解析简历')
    || message.includes('未上传简历')
    || (candidate?.status === 404 && message.includes('简历'))
    || (message.includes('简历') && (message.includes('先上传') || message.includes('解析') || message.includes('未找到') || message.includes('不存在')))
  )
}
