// @vitest-environment jsdom
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref, type App } from 'vue'
import TrialImageComposer from './TrialImageComposer.vue'
import { api } from '../../auth'

const store = vi.hoisted(() => ({ stage: vi.fn(), form: vi.fn(), clear: vi.fn() }))
vi.mock('../../auth', () => ({ api: vi.fn(), auth: { user: { id: 5, role: 'USER' } } }))
vi.mock('../../composables/usePendingImages', () => ({ usePendingImages: () => ({ ...store, stageGenerated: store.stage, warning: { value: '' }, previewUrl: () => 'data:image/jpeg;base64,AQID' }) }))
const generated = { id: '11111111-1111-4111-8111-111111111111', question: 'Rabbit and goose', contentType: 'image/jpeg', width: 480, height: 480, base64: 'AQID' }
const policy = { model: 'gpt-image-2.6-flare', quality: 'low', generationSize: '1024x1024', storedWidth: 480, dailyRequests: 5, used: 0 }
let app: App | undefined, exposed: InstanceType<typeof TrialImageComposer> | null
beforeEach(() => {
  policy.used = 0
  localStorage.clear(); exposed = null
  store.stage.mockResolvedValue({ url: 'https://devflow.invalid/pending-images/' + generated.id }); store.form.mockResolvedValue(new FormData()); store.clear.mockResolvedValue(undefined)
  vi.mocked(api).mockImplementation(async path => path === '/user/ai-images/policy' ? policy : { image: generated })
})
afterEach(() => { app?.unmount(); app = undefined; document.body.innerHTML = ''; vi.resetAllMocks() })
async function mount(initial = generated.question, remaining = 5) {
  const question = ref(initial), host = document.createElement('div'), busy = vi.fn(); document.body.append(host)
  app = createApp({ render: () => h(TrialImageComposer, { ref: (value: unknown) => { exposed = value as typeof exposed }, question: question.value, 'onUpdate:question': (value: string) => { question.value = value }, disabled: false, onBusy: busy }) }); app.mount(host)
  await vi.waitFor(() => expect(host.textContent).toContain(`오늘 남은 횟수 ${remaining}회`))
  return { host, question, busy }
}
function button(host: HTMLElement, label: string) { return [...host.querySelectorAll('button')].find(b => b.textContent === label)! }
it('automatically prepares the models chosen image without a generation button', async () => {
  const { host, busy } = await mount()
  expect(host.querySelector('button')).toBeNull()
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/user/ai-images/automatic')).toHaveLength(0)
  await exposed!.prepare({ question: generated.question, publicQuestionAccepted: true })
  await vi.waitFor(() => expect(host.querySelector('img')).not.toBeNull())
  expect(api).toHaveBeenCalledWith('/user/ai-images/automatic', 'POST', { question: generated.question, publicQuestionAccepted: true }, expect.any(AbortSignal))
  expect(store.stage).toHaveBeenCalledWith(expect.any(File), generated.id)
  const metadata = JSON.parse(localStorage.getItem('devflow-trial-image-5')!)
  expect(metadata.id).toBe(generated.id); expect(metadata.question).toBe(generated.question); expect(metadata.base64).toBeUndefined()
  expect(vi.mocked(api).mock.calls.some(([path]) => path.includes('ai-posts'))).toBe(false)
  expect(busy.mock.calls).toEqual([[true], [false]])
  expect(exposed!.hasImage).toBe(true)
})
it('retries browser storage without another paid generation when storage initially fails', async () => {
  store.stage.mockRejectedValueOnce(new Error('storage full'))
  const { host } = await mount()
  await expect(exposed!.prepare({ question: generated.question, publicQuestionAccepted: true })).rejects.toThrow('storage full')
  expect(exposed!.hasImage).toBe(true)
  button(host, '임시 저장 다시 시도').click()
  await vi.waitFor(() => expect(host.querySelector('img')).not.toBeNull())
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/user/ai-images/automatic')).toHaveLength(1)
  expect(store.stage).toHaveBeenCalledTimes(2)
})
it('restores and reuses the current accounts image, then replans when the question changes', async () => {
  const { base64: _bytes, ...metadata } = generated
  localStorage.setItem('devflow-trial-image-5', JSON.stringify(metadata))
  const { host, question } = await mount('')
  expect(question.value).toBe(generated.question); expect(host.querySelector('img')).not.toBeNull()
  await exposed!.prepare({ question: question.value, publicQuestionAccepted: true })
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/user/ai-images/automatic')).toHaveLength(0)
  await exposed!.form({ question: question.value }); expect(store.form).toHaveBeenCalledOnce()
  question.value = 'Different story'; await nextTick()
  await expect(exposed!.form({ question: question.value })).rejects.toThrow('질문이 변경되었습니다')
  vi.mocked(api).mockImplementation(async path => path === '/user/ai-images/policy' ? policy : { image: null })
  await exposed!.prepare({ question: question.value, publicQuestionAccepted: true })
  expect(exposed!.hasImage).toBe(false)
  expect(store.clear).toHaveBeenCalledWith([generated.id])
  await exposed!.clear(); expect(localStorage.getItem('devflow-trial-image-5')).toBeNull()
})
it('keeps failed automatic preparation out of the displayed allowance', async () => {
  vi.mocked(api).mockImplementation(async path => { if (path === '/user/ai-images/policy') return policy; throw new Error('generation failed') })
  const { host } = await mount()
  await expect(exposed!.prepare({ question: generated.question, publicQuestionAccepted: true })).rejects.toThrow('generation failed')
  expect(host.textContent).toContain('오늘 남은 횟수 5회'); expect(store.stage).not.toHaveBeenCalled()
})
it('allows model-selected text-only publication at the image limit and reuses the decision on retry', async () => {
  policy.used = 5
  vi.mocked(api).mockImplementation(async path => path === '/user/ai-images/policy' ? policy : { image: null })
  await mount('Explain dependency injection', 0)
  const input = { question: 'Explain dependency injection', publicQuestionAccepted: true }
  await exposed!.prepare(input); await exposed!.prepare(input)
  expect(exposed!.hasImage).toBe(false); expect(store.stage).not.toHaveBeenCalled()
  expect(vi.mocked(api).mock.calls.filter(([path]) => path === '/user/ai-images/automatic')).toHaveLength(1)
})
