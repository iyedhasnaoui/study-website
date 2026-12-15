import { expect, it, vi } from 'vitest'

import { submitLearningMaterial, updateLearningMaterial } from '../features/zitouna/api'
import { apiClient } from '../lib/apiClient'

it('serializes proposed tags in the learning-material creation payload', async () => {
  vi.spyOn(apiClient, 'post').mockResolvedValue({ data: { id: 21 } } as never)
  const file = new File(['%PDF-1.4 test'], 'notes.pdf', { type: 'application/pdf' })

  await submitLearningMaterial({
    title: 'Lecture notes',
    type: 'PDF',
    tags: {
      topicIds: [6],
      proposals: [{ name: 'New material topic', field: 'TOPIC' }],
    },
  }, file)

  const formData = vi.mocked(apiClient.post).mock.calls[0][1] as FormData
  const payload = JSON.parse(await (formData.get('payload') as Blob).text())
  expect(payload.tags.topicIds).toEqual([6])
  expect(payload.tags.proposals).toEqual([{ name: 'New material topic', field: 'TOPIC' }])
})
it('sends a material edit as JSON, or as multipart when it replaces the file', async () => {
  const put = vi.spyOn(apiClient, 'put').mockResolvedValue({ data: { id: 21 } } as never)

  await updateLearningMaterial(21, { title: 'Notes', type: 'PDF' })
  expect(put.mock.calls[0][1]).toEqual({ title: 'Notes', type: 'PDF' })

  const file = new File(['ID3'], 'talk.mp3', { type: 'audio/mpeg' })
  await updateLearningMaterial(21, { title: 'Notes', type: 'AUDIO' }, file)
  const formData = put.mock.calls[1][1] as FormData
  expect(put.mock.calls[1][0]).toBe('/api/learning-materials/21')
  expect(formData.get('file')).toBe(file)
  expect(JSON.parse(await (formData.get('payload') as Blob).text())).toEqual({ title: 'Notes', type: 'AUDIO' })
})
