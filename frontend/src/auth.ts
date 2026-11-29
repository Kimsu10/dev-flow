import { reactive } from 'vue'
import { router } from './router'
export interface Profile { id: number; username: string; email: string; role: 'ADMIN' | 'USER' | 'SYSTEM'; status: string }
export const auth = reactive<{ user: Profile | null; ready: boolean }>({ user: null, ready: false })
let restoring: Promise<void> | undefined
let sessionRevision = 0
const messages: Record<string, string> = {
  LOGIN_RATE_LIMITED: '로그인 요청이 많습니다. 잠시 후 다시 시도해 주세요.',
  PASSWORD_CHANGE_RATE_LIMITED: '비밀번호 변경 요청이 많습니다. 잠시 후 다시 시도해 주세요.',
  INVALID_CURRENT_PASSWORD: '현재 비밀번호가 올바르지 않습니다.',
  INVALID_PASSWORD: '새 비밀번호는 12자 이상, UTF-8 기준 72바이트 이하여야 합니다.',
  PASSWORD_UNCHANGED: '대상 계정의 기존 비밀번호와 다른 비밀번호를 입력해 주세요.',
  POST_CONFLICT: '다른 곳에서 수정된 글입니다. 입력 내용은 유지됩니다. 최신 글을 확인한 뒤 다시 편집하세요.',
  AI_NOT_CONFIGURED: '백엔드에 OpenAI API 키가 설정되지 않았습니다. 서버 환경에 OPENAI_API_KEY를 설정하고 백엔드를 재시작하세요.',
  SESSION_NOT_ESTABLISHED: '로그인 세션 쿠키가 확인되지 않습니다. 접속 주소와 서버의 쿠키 설정을 확인하세요.',
  AI_UNAVAILABLE: 'AI 조사 요청을 완료하지 못했습니다. 잠시 후 다시 시도하세요.',
  AI_UNVERIFIED: '완성된 AI 초안을 받지 못했습니다. 다시 시도하세요.',
  AI_OUTPUT_LIMIT: 'AI 출력 토큰 한도에 도달해 글을 완성하지 못했습니다. 질문 범위를 줄여 다시 시도하세요.',
  AI_BUSY: '진행 중인 AI 조사가 있습니다. 잠시 후 다시 시도하세요.',
  TRIAL_DAILY_LIMIT: '오늘의 AI 체험 횟수를 모두 사용했습니다. 한국 시간 기준 내일 다시 시도해 주세요.',
  AI_IMAGE_DAILY_LIMIT: '오늘의 이미지 생성 횟수를 모두 사용했습니다. 한국 시간 기준 내일 다시 시도해 주세요.',
  AI_IMAGE_BUSY: '다른 이미지가 생성 중입니다. 잠시 후 다시 시도해 주세요.',
  AI_IMAGE_UNAVAILABLE: '이미지 생성에 실패했습니다. 잠시 후 다시 시도해 주세요.',
  AI_IMAGE_NOT_FOUND: '생성 이미지를 찾을 수 없습니다. 본인 계정의 이미지를 사용해 주세요.',
  AI_IMAGE_QUESTION_CHANGED: '질문이 변경되었습니다. AI 글 발행을 다시 눌러 현재 질문으로 준비해 주세요.',
  TRIAL_NOT_CONFIGURED: '체험용 글쓰기 설정을 불러올 수 없습니다. 관리자에게 문의해 주세요.',
  IMAGE_STORAGE_NOT_CONFIGURED: '백엔드에 S3_BUCKET_NAME과 AWS 자격 증명을 설정한 뒤 다시 저장하세요.',
  IMAGE_STORAGE_AUTH_REQUIRED: 'AWS 인증이 없거나 만료되었습니다. 백엔드의 AWS 프로필로 다시 로그인한 뒤 저장하세요. 첨부 이미지는 브라우저에 유지됩니다.',
  IMAGE_UPLOAD_FAILED: 'S3 이미지 저장에 실패했습니다. 글은 저장되지 않았으며 첨부 파일은 브라우저에 유지됩니다.',
  INVALID_IMAGES: '이미지는 PNG·JPEG·GIF·WebP 형식으로 개별 5MB, 최대 10개·총 25MB까지 첨부할 수 있습니다.',
}
export class ApiError extends Error { status: number; code?: string; constructor(status: number, code?: string) { super((code && messages[code]) || (status === 401 ? '로그인이 필요합니다.' : status === 403 ? '접근 권한이 없거나 보안 토큰이 만료되었습니다.' : status === 409 ? '이미 사용 중인 계정이거나 데이터가 충돌합니다.' : '요청을 처리하지 못했습니다. 입력 내용을 확인하세요.')); this.status = status; this.code = code } }
export async function api<T>(path: string, method = 'GET', body?: unknown, signal?: AbortSignal): Promise<T> {
  const revision = sessionRevision
  const headers: Record<string, string> = {}
  if (method !== 'GET') {
    const csrf = await fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store', signal })
    if (!csrf.ok) throw new ApiError(csrf.status)
    const { data } = await csrf.json()
    headers[data.headerName] = data.token
    if (body !== undefined && !(body instanceof FormData)) headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(`/api${path}`, { method, headers, credentials: 'same-origin', cache: 'no-store', signal, body: body instanceof FormData ? body : body === undefined ? undefined : JSON.stringify(body) })
  if (!response.ok) {
    if (response.status === 401 && path !== '/auth/login' && revision === sessionRevision) {
      auth.user = null
      if (router.currentRoute.value.meta.admin || router.currentRoute.value.meta.author) void router.replace('/login')
    }
    if (response.status === 403 && revision === sessionRevision && (router.currentRoute.value.meta.admin || router.currentRoute.value.meta.author)) void router.replace('/forbidden')
    let code: string | undefined
    try { const body = await response.json(); if (Object.hasOwn(messages, body?.error?.code)) code = body.error.code } catch { /* Keep the status-based error for non-JSON responses. */ }
    throw new ApiError(response.status, code)
  }
  return (await response.json()).data as T
}
export function restoreAuth(recheck = false): Promise<void> {
  if (auth.ready && !recheck) return Promise.resolve()
  return restoring ??= (async () => {
    const revision = sessionRevision
    try {
      const profile = await api<Profile>('/auth/me')
      if (revision === sessionRevision) { auth.user = profile; auth.ready = true }
    } catch (error) {
      if (revision !== sessionRevision) return
      if (!(error instanceof ApiError) || error.status !== 401) throw error
      auth.user = null; auth.ready = true
    }
    finally { restoring = undefined }
  })()
}
export async function login(username: string, password: string) {
  await api<Profile>('/auth/login', 'POST', { username, password })
  const revision = ++sessionRevision
  try {
    const profile = await api<Profile>('/auth/me')
    if (revision === sessionRevision) { auth.user = profile; auth.ready = true }
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) throw new ApiError(401, 'SESSION_NOT_ESTABLISHED')
    throw error
  }
}
export async function logout() {
  await api('/auth/logout', 'POST')
  sessionRevision++
  auth.user = null; auth.ready = true
  await router.replace('/')
}
