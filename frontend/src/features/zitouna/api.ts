import {apiClient} from '../../lib/apiClient'
import type {
    FaqEntry,
    FeedArea,
    FeedItem,
    LearningMaterial,
    ModerationQueueItem,
    TagField,
    TagStatus,
    TagCreatePayload,
    TagTypeDefinition,
    TagTypePayload,
    ZitounaTag,
} from './types'

export const TAGS_UPDATED_EVENT = 'study-website:tags-updated'

export function notifyTagsUpdated(): void {
    window.dispatchEvent(new Event(TAGS_UPDATED_EVENT))
}

export async function getTags(field?: TagField, status?: TagStatus): Promise<ZitounaTag[]> {
    const response = await apiClient.get<ZitounaTag[]>('/api/tags', {params: field || status ? {field, status} : undefined})
    return response.data
}

export interface ApprovedRoadmapItem {
    id: number
    title: string
}

export async function getApprovedRoadmapTitles(): Promise<ApprovedRoadmapItem[]> {
    const response = await apiClient.get<ApprovedRoadmapItem[]>('/api/roadmaps/approved-titles')
    return response.data
}

export async function getTagTypes(): Promise<TagTypeDefinition[]> {
    const response = await apiClient.get<TagTypeDefinition[]>('/api/tag-types')
    return response.data
}


export interface PaginatedResponse<T> {
    content: T[]
    page: number
    size: number
    total: number
    totalPages: number
}

export async function getZitounaFeed(filters: {
    query?: string
    areas?: FeedArea[]
    tagIds?: number[]
    page?: number
    size?: number
}): Promise<FeedItem[] | PaginatedResponse<FeedItem>> {
    const response = await apiClient.get<FeedItem[] | PaginatedResponse<FeedItem>>('/api/zitouna/feed', {
        params: {
            q: filters.query || undefined,
            areas: filters.areas?.length ? filters.areas.join(',') : undefined,
            tagIds: filters.tagIds?.length ? filters.tagIds.join(',') : undefined,
            page: filters.page ?? undefined,
            size: filters.size ?? undefined,
        },
    })
    return response.data
}

export async function getLearningMaterials(params?: {
    includeMine?: boolean
    query?: string
    tagIds?: number[]
    page?: number
    size?: number
}): Promise<LearningMaterial[] | PaginatedResponse<LearningMaterial>> {
    const response = await apiClient.get<LearningMaterial[] | PaginatedResponse<LearningMaterial>>('/api/learning-materials', {
        params: {
            includeMine: params?.includeMine ?? false,
            q: params?.query && params.query.trim().length > 0 ? params.query.trim() : undefined,
            tagIds: params?.tagIds && params.tagIds.length > 0 ? params.tagIds.join(',') : undefined,
            page: params?.page ?? undefined,
            size: params?.size ?? undefined,
        },
    })
    return response.data
}

export async function getLearningMaterial(id: number): Promise<LearningMaterial> {
    const response = await apiClient.get<LearningMaterial>(`/api/learning-materials/${id}`)
    return response.data
}

/**
 * The owner's edit of the details and tags, optionally with a replacement file. An approved material (file included)
 * stays public until the edit is approved.
 */
export async function updateLearningMaterial(id: number, payload: Record<string, unknown>, file?: File | null): Promise<LearningMaterial> {
    if (!file) {
        const response = await apiClient.put<LearningMaterial>(`/api/learning-materials/${id}`, payload)
        return response.data
    }
    const formData = new FormData()
    formData.append('file', file)
    formData.append('payload', new Blob([JSON.stringify(payload)], {type: 'application/json'}))
    const response = await apiClient.put<LearningMaterial>(`/api/learning-materials/${id}`, formData, {
        headers: {'Content-Type': 'multipart/form-data'},
    })
    return response.data
}

export async function deleteLearningMaterial(id: number): Promise<void> {
    await apiClient.delete(`/api/admin/learning-materials/${id}`)
}

/** The author's delete: removed at once when never approved, otherwise a request for an administrator. */
export async function deleteOwnLearningMaterial(id: number): Promise<'deleted' | 'requested'> {
    const response = await apiClient.delete(`/api/learning-materials/${id}`)
    return response.status === 202 ? 'requested' : 'deleted'
}

export async function withdrawMaterialDeletion(id: number): Promise<void> {
    await apiClient.delete(`/api/learning-materials/${id}/deletion-request`)
}

export async function submitLearningMaterial(
    payload: {
        title: string
        description?: string
        type: string
        gradeNote?: string
        solutionApproach?: string
        methodUsed?: string
        roadmapFollowed?: string
        tags?: {
            homeInstitutionId?: number | null
            partnerInstitutionId?: number | null
            institutionIds?: number[]
            programIds?: number[]
            topicIds?: number[]
            subtopicIds?: number[]
            proposals?: { name: string; field: TagField; typeId?: number; parentId?: number | null }[]
        }
    },
    file: File,
): Promise<LearningMaterial> {
    const formData = new FormData()
    formData.append('file', file)

    // Construct JSON object matching ZitounaDtos.LearningMaterialRequest
    const materialPayload = {
        title: payload.title,
        description: payload.description || '',
        type: payload.type,
        gradeNote: payload.gradeNote || '',
        solutionApproach: payload.solutionApproach || '',
        methodUsed: payload.methodUsed || '',
        roadmapFollowed: payload.roadmapFollowed || '',
        tags: {
            homeInstitutionId: payload.tags?.homeInstitutionId ?? null,
            partnerInstitutionId: payload.tags?.partnerInstitutionId ?? null,
            institutionIds: payload.tags?.institutionIds ?? [],
            programIds: payload.tags?.programIds ?? [],
            topicIds: payload.tags?.topicIds ?? [],
            subtopicIds: payload.tags?.subtopicIds ?? [],
            proposals: payload.tags?.proposals ?? [],
        },
    }

    formData.append(
        'payload',
        new Blob([JSON.stringify(materialPayload)], { type: 'application/json' }),
    )

    const response = await apiClient.post<LearningMaterial>('/api/learning-materials', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
    })

    return response.data
}

export async function getFaq(filters?: {
    query?: string
    tagIds?: number[]
    page?: number
    size?: number
}): Promise<FaqEntry[] | PaginatedResponse<FaqEntry>> {
    const response = await apiClient.get<FaqEntry[] | PaginatedResponse<FaqEntry>>('/api/faq', {
        params: {
            q: filters?.query || undefined,
            tagIds: filters?.tagIds?.length ? filters.tagIds.join(',') : undefined,
            page: filters?.page ?? undefined,
            size: filters?.size ?? undefined,
        },
    })
    return response.data
}

export async function createFaq(payload: {
    question: string;
    answer: string;
    published: boolean;
    tags?: Record<string, unknown>
}): Promise<FaqEntry> {
    const response = await apiClient.post<FaqEntry>('/api/admin/faq', payload)
    return response.data
}

// Omit the 'tags' array from the Partial payload and replace it with an optional tag selection
export async function updateFaq(id: number, payload: Partial<Omit<FaqEntry, 'tags'> & {
    tags: Record<string, unknown>
}>): Promise<FaqEntry> {
    const response = await apiClient.patch<FaqEntry>(`/api/admin/faq/${id}`, payload)
    return response.data
}

export async function deleteFaq(id: number): Promise<void> {
    await apiClient.delete(`/api/admin/faq/${id}`)
}

export async function createTagType(payload: TagTypePayload): Promise<TagTypeDefinition> {
    const response = await apiClient.post<TagTypeDefinition>('/api/admin/tag-types', payload)
    return response.data
}

export async function createTag(payload: TagCreatePayload): Promise<ZitounaTag> {
    const response = await apiClient.post<ZitounaTag>('/api/admin/tags', payload)
    return response.data
}

export async function getModerationQueue(params?: {
    itemId?: number
    query?: string
    areas?: ModerationQueueItem['area'][]
    tagIds?: number[]
    page?: number
    size?: number
}): Promise<PaginatedResponse<ModerationQueueItem> | ModerationQueueItem[]> {
    const response = await apiClient.get<PaginatedResponse<ModerationQueueItem> | ModerationQueueItem[]>('/api/admin/moderation', {
        params: {
            itemId: params?.itemId,
            q: params?.query || undefined,
            areas: params?.areas?.length ? params.areas.join(',') : undefined,
            tagIds: params?.tagIds?.length ? params.tagIds.join(',') : undefined,
            page: params?.page ?? undefined,
            size: params?.size ?? undefined,
        },
    })
    return response.data
}

export async function moderate(
    item: ModerationQueueItem,
    decision: 'approve' | 'reject' | 'needs-fixing' | 'withdraw',
    note = '',
): Promise<void> {
    await apiClient.post(`/api/admin/moderation/${item.area}/${item.id}/${decision}`, {note, version: item.details?.version})
}

export async function editQueuedItem(item: ModerationQueueItem, payload: Record<string, unknown>): Promise<void> {
    await apiClient.put(`/api/admin/moderation/${item.area}/${item.id}`, payload)
}

export async function getTagProposals(): Promise<ZitounaTag[]> {
    const response = await apiClient.get<ZitounaTag[]>('/api/admin/tags/proposals')
    return response.data
}

/** Published contributions this edit would send to "needs fixing"; rejects with the server's reason when not allowed. */
export async function getTagEditImpact(id: number, name: string, typeId: number): Promise<number> {
    const response = await apiClient.get<{affected: number}>(`/api/admin/tags/${id}/edit-impact`, {params: {name, typeId}})
    return response.data.affected
}

export async function updateTag(id: number, name: string, typeId: number): Promise<{tag: ZitounaTag, needsFixing: number}> {
    const response = await apiClient.put<{tag: ZitounaTag, needsFixing: number}>(`/api/admin/tags/${id}`, {name, typeId})
    return response.data
}

export async function mergeTags(ids: number[], name: string, typeId: number, field: string): Promise<void> {
    await apiClient.post('/api/admin/tags/merge', {ids, name, typeId, field})
}

export async function decideTag(
    tag: ZitounaTag,
    decision: 'approve' | 'reject',
    typeId?: number,
): Promise<void> {
    if (decision === 'approve') {
        await apiClient.post(`/api/admin/tags/${tag.id}/approve`, {typeId, aliases: tag.aliases})
    } else {
        await apiClient.post(`/api/admin/tags/${tag.id}/reject`, {note: 'Not part of the approved taxonomy'})
    }
}