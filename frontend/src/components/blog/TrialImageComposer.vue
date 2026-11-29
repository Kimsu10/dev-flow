<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api, auth } from '../../auth'
import { usePendingImages } from '../../composables/usePendingImages'

const question = defineModel<string>('question', { required: true })
defineProps<{ disabled: boolean }>()
const emit = defineEmits<{ busy: [value: boolean] }>()
interface Policy { model: string; quality: string; generationSize: string; storedWidth: number; dailyRequests: number; used: number }
interface Image { id: string; question: string; contentType: string; width: number; height: number }
interface Generated extends Image { base64: string }
const policy = ref<Policy | null>(null), image = ref<Image | null>(null), generated = ref<Generated | null>(null)
const plannedQuestion = ref('')
const busy = ref(false), error = ref(''), notice = ref(''), markdown = ref('')
const pending = usePendingImages(markdown, auth.user!.id)
const controller = new AbortController(), key = `devflow-trial-image-${auth.user!.id}`
const remaining = computed(() => policy.value ? Math.max(0, policy.value.dailyRequests - policy.value.used) : 0)
const preview = computed(() => image.value ? pending.previewUrl(image.value.id) : '')
const hasImage = computed(() => !!image.value || !!generated.value)
const changedQuestion = computed(() => image.value && image.value.question !== question.value.trim())
async function loadPolicy() {
  try { policy.value = await api<Policy>('/user/ai-images/policy', 'GET', undefined, controller.signal) }
  catch (cause) { if (!controller.signal.aborted) error.value = cause instanceof Error ? cause.message : '이미지 설정을 불러오지 못했습니다.' }
}
onMounted(async () => {
  try {
    const raw = localStorage.getItem(key)
    if (raw) {
      const saved: unknown = JSON.parse(raw)
      if (saved && typeof saved === 'object') {
        const data = saved as Partial<Image> & { kind?: string }
        if (data.kind === 'text' && typeof data.question === 'string' && data.question.trim() && data.question.length <= 1000) {
          plannedQuestion.value = data.question
          if (!question.value.trim()) question.value = data.question
        }
        if (typeof data.id === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(data.id)
          && typeof data.question === 'string' && data.question.trim() && data.question.length <= 1000
          && data.contentType === 'image/jpeg' && Number.isInteger(data.width) && data.width! > 0 && data.width! <= 480
          && Number.isInteger(data.height) && data.height! > 0 && data.height! <= 2048) {
          image.value = data as Image
          markdown.value = `![AI 생성 이미지](<https://devflow.invalid/pending-images/${data.id}>)`
          if (!question.value.trim()) question.value = data.question
          notice.value = '임시 보관한 이미지를 복원했습니다.'
        }
      }
    }
  } catch { notice.value = '브라우저 임시 이미지 정보를 복원하지 못했습니다.' }
  await loadPolicy()
})
onBeforeUnmount(() => controller.abort())
async function storeGenerated() {
  if (!generated.value) return
  const data = generated.value
  if (data.contentType !== 'image/jpeg' || !data.base64 || data.base64.length > 7_000_000) throw new Error('이미지 응답을 확인하세요.')
  const bytes = Uint8Array.from(atob(data.base64), char => char.charCodeAt(0))
  await pending.stageGenerated(new File([bytes], 'AI 생성 이미지.jpg', { type: data.contentType }), data.id)
  const previous = image.value?.id
  markdown.value = `![AI 생성 이미지](<https://devflow.invalid/pending-images/${data.id}>)`
  image.value = { id: data.id, question: data.question, contentType: data.contentType, width: data.width, height: data.height }
  try { localStorage.setItem(key, JSON.stringify(image.value)) }
  catch { notice.value = '이미지는 보관했지만 복원 정보를 저장하지 못했습니다. 이 화면에서 발행해 주세요.' }
  generated.value = null
  if (previous && previous !== data.id) void pending.clear([previous]).catch(() => {})
}
async function prepare(input: { question: string; publicQuestionAccepted: boolean }) {
  if (busy.value) throw new Error('AI 글을 준비하고 있습니다. 잠시 기다려 주세요.')
  if (image.value?.question === input.question && !generated.value) return
  if (plannedQuestion.value === input.question && !image.value && !generated.value) return
  busy.value = true; emit('busy', true); error.value = ''; notice.value = ''
  const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(300000)])
  try {
    if (generated.value?.question === input.question) { await storeGenerated(); return }
    const result = await api<{ image: Generated | null }>('/user/ai-images/automatic', 'POST', input, signal)
    if (controller.signal.aborted) throw new Error('AI 글 준비가 중단되었습니다.')
    if (!result || !Object.hasOwn(result, 'image')) throw new Error('이미지 필요 여부를 확인하지 못했습니다. 다시 시도해 주세요.')
    if (result.image === null) {
      await remove(); plannedQuestion.value = input.question
      try { localStorage.setItem(key, JSON.stringify({ kind: 'text', question: input.question })) } catch { /* Text publication can proceed without cached planning. */ }
      notice.value = '이 질문은 글만으로 작성합니다.'
      return
    }
    if (result.image.question !== input.question) throw new Error('요청한 질문과 이미지 응답이 다릅니다.')
    generated.value = result.image
    // Keep the paid response in memory if browser storage fails, so storing can be retried without regenerating.
    if (policy.value) policy.value.used++
    await storeGenerated()
    notice.value ||= '이미지를 브라우저에 보관했습니다. 글 발행 시 S3에 저장됩니다.'
  } catch (cause) { throw signal.aborted ? new Error('AI 이미지 준비 시간이 초과되었습니다. 다시 시도해 주세요.') : cause instanceof Error ? cause : new Error('이미지 준비에 실패했습니다.') }
  finally { busy.value = false; emit('busy', false); if (!controller.signal.aborted) await loadPolicy() }
}
async function retryStorage() {
  error.value = ''
  try { await storeGenerated() } catch { error.value = '브라우저에 이미지를 저장하지 못했습니다. 저장 공간을 확인해 주세요.' }
}
async function remove() {
  const id = image.value?.id
  image.value = null; generated.value = null; plannedQuestion.value = ''; markdown.value = ''; notice.value = ''; error.value = ''
  try { localStorage.removeItem(key) } catch { notice.value = '임시 이미지 복원 정보를 지우지 못했습니다.' }
  if (id) { try { await pending.clear([id]) } catch { /* A removed attachment must stay removed from this submission. */ } }
}
async function form(post: unknown) {
  if (generated.value) await storeGenerated()
  if (!image.value) throw new Error('생성 이미지를 먼저 보관해 주세요.')
  if (changedQuestion.value) throw new Error('질문이 변경되었습니다. AI 글 발행을 다시 눌러 현재 질문으로 준비해 주세요.')
  return pending.form(post)
}
defineExpose({ hasImage, prepare, form, clear: remove })
</script>

<template>
  <section class="trial-image-composer" aria-label="AI 이미지 생성" :aria-busy="busy">
    <p>질문에 이미지가 필요하면 AI가 자동으로 생성해 함께 발행합니다. <template v-if="policy">이미지는 하루 {{ policy.dailyRequests }}회 · 오늘 남은 횟수 {{ remaining }}회</template></p>
    <p class="image-note">글만으로 충분한 질문에는 이미지를 만들지 않습니다. 생성 이미지는 저화질 1장·가로 최대 480px로 저장되며 글과 함께 공개됩니다.</p>
    <div class="image-actions">
      <button v-if="generated" type="button" :disabled="disabled || busy" @click="retryStorage">임시 저장 다시 시도</button>
      <button v-if="!policy" type="button" :disabled="busy" @click="loadPolicy">이미지 설정 다시 불러오기</button>
    </div>
    <p v-if="busy" role="status">AI가 질문에 이미지가 필요한지 판단하고, 필요한 이미지를 준비하고 있습니다.</p>
    <img v-if="preview" :src="preview" :width="image?.width" :height="image?.height" alt="생성된 AI 이미지 미리보기" />
    <p v-if="changedQuestion" role="status">질문이 변경되었습니다. 발행할 때 새 질문에 맞춰 이미지 필요 여부를 다시 판단합니다.</p>
    <p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="pending.warning.value" role="alert">{{ pending.warning.value }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
  </section>
</template>

<style scoped>
.trial-image-composer { margin-top: 16px; padding: 16px 0; border-top: 1px solid var(--terminal-border); font-size: 12px; line-height: 1.7; }
p { margin: 0 0 10px; }
.image-note { color: var(--terminal-muted); }
.image-actions { display: flex; flex-wrap: wrap; gap: 8px; }
img { display: block; width: min(100%, 480px); height: auto; margin-top: 16px; border-radius: 6px; }
[role='alert'] { color: var(--terminal-error-text); }
</style>
