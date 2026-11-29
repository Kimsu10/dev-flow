// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import HomeAiPublisher from './HomeAiPublisher.vue'
import { api, auth } from '../../auth'
vi.mock('../../auth', () => ({ api: vi.fn(), auth: { user: { role: 'ADMIN', id: 5 } } }))
let app: App | undefined
const draft = { id: '11111111-1111-4111-8111-111111111111', question: 'Question\nMore context', contentMarkdown: '# Generated title\n\nBody', sources: [{ title: 'Docs', url: 'https://example.com/docs' }] }
beforeEach(() => { auth.user!.role = 'ADMIN'; localStorage.removeItem('ksnote-ai-terminal-theme'); vi.mocked(api).mockImplementation(async path => path === '/categories' ? [{ id: 25, name: 'Spring Boot' }] : path === '/admin/ai-drafts' ? draft : { id: 123 }) })
afterEach(() => { app?.unmount(); app = undefined; document.body.innerHTML = ''; vi.restoreAllMocks(); vi.resetAllMocks(); localStorage.removeItem('ksnote-ai-terminal-theme') })
async function mount() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: HomeAiPublisher }, { path: '/posts/:id', name: 'post-detail', component: { template: '<p>Detail</p>' } }] })
  await router.push('/')
  const host = document.createElement('div'); document.body.append(host)
  app = createApp({ template: '<router-view />' }).use(router); app.mount(host)
  await vi.waitFor(() => expect(host.querySelectorAll('option')).toHaveLength(2))
  const question = host.querySelector('textarea')!; question.value = draft.question; question.dispatchEvent(new Event('input'))
  const category = host.querySelector('select')!; category.value = '25'; category.dispatchEvent(new Event('change')); await nextTick()
  return { host, router }
}
it('switches terminal modes without changing the draft or submitting it, and remembers the choice', async () => {
  const { host } = await mount()
  const calls = vi.mocked(api).mock.calls.length
  expect(host.querySelector('.terminal-question-label')?.textContent).not.toContain('$')
  expect(host.querySelector('.terminal-dots')).toBeNull()
  expect(host.querySelector('form')?.getAttribute('data-theme')).toBe('light')
  expect(host.querySelectorAll('.terminal-theme-button')).toHaveLength(1)
  expect(host.querySelector('[aria-label="라이트 모드"]')).toBeNull()
  expect(host.querySelector('.terminal-status')).toBeNull()
  expect(host.textContent).not.toContain('Markdown 초안 + 출처')
  host.querySelector<HTMLButtonElement>('[aria-label="다크 모드"]')!.click(); await nextTick()
  expect(host.querySelector('form')?.getAttribute('data-theme')).toBe('dark')
  expect(host.querySelector('[aria-label="다크 모드"]')).toBeNull()
  expect(host.querySelectorAll('.terminal-theme-button')).toHaveLength(1)
  expect(localStorage.getItem('ksnote-ai-terminal-theme')).toBe('dark')
  expect(host.querySelector('textarea')?.value).toBe(draft.question)
  expect(host.querySelector('select')?.value).toBe('25')
  expect(api).toHaveBeenCalledTimes(calls)
  host.querySelector<HTMLButtonElement>('[aria-label="라이트 모드"]')!.click(); await nextTick()
  expect(host.querySelector('form')?.getAttribute('data-theme')).toBe('light')
})
it('restores light mode and can switch even when browser storage rejects writes', async () => {
  localStorage.setItem('ksnote-ai-terminal-theme', 'light')
  const { host } = await mount()
  expect(host.querySelector('form')?.getAttribute('data-theme')).toBe('light')
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('storage denied') })
  host.querySelector<HTMLButtonElement>('[aria-label="다크 모드"]')!.click(); await nextTick()
  expect(host.querySelector('form')?.getAttribute('data-theme')).toBe('dark')
})
it('creates and selects a category for an administrator without publishing', async () => {
  const { host } = await mount()
  vi.mocked(api).mockResolvedValueOnce({ id: 26, name: '새 카테고리' })
  host.querySelector<HTMLButtonElement>('button[aria-label="카테고리 추가"]')!.click()
  await nextTick()
  const name = host.querySelector<HTMLInputElement>('input[aria-label="카테고리 이름"]')!
  name.value = '  새 카테고리  '
  name.dispatchEvent(new Event('input'))
  name.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }))
  await vi.waitFor(() => expect(host.querySelector('select')?.value).toBe('26'))
  expect(api).toHaveBeenCalledWith('/admin/categories', 'POST', { name: '새 카테고리' }, expect.any(AbortSignal))
  expect(vi.mocked(api).mock.calls.map(([path]) => path)).toEqual(['/categories', '/admin/categories'])
})
it.each([{ sources: draft.sources }, { sources: [] }])('publishes with optional sources, retaining the question and category (%j)', async ({ sources }) => {
  vi.mocked(api).mockImplementation(async path => path === '/categories' ? [{ id: 25, name: 'Spring Boot' }] : path === '/admin/ai-drafts' ? { ...draft, sources } : { id: 123 })
  const { host, router } = await mount()
  expect(host.textContent).toContain('즉시 공개됩니다')
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/posts/123'))
  expect(api).toHaveBeenCalledWith('/admin/ai-drafts', 'POST', { question: draft.question, publicQuestionAccepted: true }, expect.any(AbortSignal))
  expect(api).toHaveBeenCalledWith('/admin/posts', 'POST', expect.objectContaining({ title: 'Generated title', contentMarkdown: draft.contentMarkdown, aiDraftId: draft.id, categoryId: 25, visibility: 'PUBLIC' }), expect.any(AbortSignal))
})
it('shows the server trial model and only the trial category, and uses the user publication endpoint', async () => {
  auth.user!.role = 'USER'
  vi.mocked(api).mockImplementation(async path => path === '/user/ai-policy' ? { category: { id: 25, name: '체험용' }, model: 'gpt-6-luna', maxQuestionLength: 1000 }
    : path === '/user/ai-images/policy' ? { dailyRequests: 5, used: 0 }
    : path === '/user/ai-images/automatic' ? { image: null } : { id: 123 })
  const { host, router } = await mount()
  expect(host.textContent).toContain('테스트 사용자는 가장 저렴한 gpt-6-luna로 고정됩니다.')
  expect(host.querySelector('textarea')?.maxLength).toBe(1000)
  expect([...host.querySelectorAll('option')].map(o => o.textContent)).toEqual(['카테고리 선택', '체험용'])
  host.querySelector<HTMLButtonElement>('button[aria-label="카테고리 추가"]')!.click()
  await nextTick()
  expect(host.querySelector('.home-ai-category-message')?.textContent).toBe('관리자만 추가 가능합니다. 관리자에게 문의주세요')
  expect(host.querySelector('input[aria-label="카테고리 이름"]')).toBeNull()
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/posts/123'))
  expect(api).toHaveBeenCalledWith('/user/ai-posts', 'POST', { question: draft.question, publicQuestionAccepted: true }, expect.any(AbortSignal))
  expect(api).toHaveBeenCalledWith('/user/ai-images/automatic', 'POST', { question: draft.question, publicQuestionAccepted: true }, expect.any(AbortSignal))
  expect(vi.mocked(api).mock.calls.some(([path]) => path.startsWith('/admin'))).toBe(false)
})
it('rejects unsafe source metadata and retains the input after failure', async () => {
  const { host, router } = await mount()
  vi.mocked(api).mockResolvedValueOnce({ ...draft, sources: [{ title: 'Unsafe', url: 'javascript:alert(1)' }] })
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(host.querySelector('[role="alert"]')).not.toBeNull())
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/admin/posts')).toHaveLength(0)
  expect(host.querySelector('textarea')?.value).toBe(draft.question)
  expect(router.currentRoute.value.path).toBe('/')
})
it('reuses completed research when publication fails instead of charging for research again', async () => {
  const { host } = await mount()
  vi.mocked(api).mockImplementation(async path => { if (path === '/admin/ai-drafts') return draft; throw new Error('Publish failed') })
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(host.querySelector('[role="alert"]')?.textContent).toBe('Publish failed'))
  vi.mocked(api).mockResolvedValue({ id: 123 })
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/admin/posts')).toHaveLength(2))
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/admin/ai-drafts')).toHaveLength(1)
})
