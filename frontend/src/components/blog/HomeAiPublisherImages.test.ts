// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { createApp, type App } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import HomeAiPublisher from './HomeAiPublisher.vue'
import { api } from '../../auth'
const image = vi.hoisted(() => ({ prepare: vi.fn(), form: vi.fn(), clear: vi.fn() }))
vi.mock('../../auth', () => ({ api: vi.fn(), auth: { user: { id: 5, role: 'USER' } } }))
vi.mock('./TrialImageComposer.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return { default: defineComponent({ setup(_props, { expose }) { expose({ hasImage: true, ...image }); return () => h('p', 'Stored generated image') } }) }
})
let app: App | undefined
afterEach(() => { app?.unmount(); app = undefined; document.body.innerHTML = ''; vi.resetAllMocks() })
it('publishes a stored generated image as multipart and preserves it when saving fails', async () => {
  const payload = new FormData(); image.form.mockResolvedValue(payload); image.clear.mockResolvedValue(undefined)
  let attempts = 0
  vi.mocked(api).mockImplementation(async path => {
    if (path === '/user/ai-policy') return { category: { id: 25, name: '체험용' }, model: 'gpt-6-luna', maxQuestionLength: 1000 }
    if (path === '/user/ai-posts/with-images') { if (++attempts === 1) throw new Error('S3 unavailable'); return { id: 123 } }
    throw new Error('Unexpected API')
  })
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: HomeAiPublisher }, { path: '/posts/:id', name: 'post-detail', component: { template: '<p>Detail</p>' } }] })
  await router.push('/'); const host = document.createElement('div'); document.body.append(host)
  app = createApp({ template: '<router-view />' }).use(router); app.mount(host)
  await vi.waitFor(() => expect(host.querySelectorAll('option')).toHaveLength(2))
  const question = host.querySelector('textarea')!; question.value = 'Rabbit and goose'; question.dispatchEvent(new Event('input'))
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(host.textContent).toContain('S3 unavailable')); expect(image.clear).not.toHaveBeenCalled()
  host.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
  await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/posts/123'))
  expect(api).toHaveBeenCalledWith('/user/ai-posts/with-images', 'POST', payload, expect.any(AbortSignal)); expect(image.clear).toHaveBeenCalledOnce()
  expect(image.prepare).toHaveBeenCalledWith({ question: 'Rabbit and goose', publicQuestionAccepted: true })
  expect(image.form).toHaveBeenCalledWith({ question: 'Rabbit and goose', publicQuestionAccepted: true })
})
