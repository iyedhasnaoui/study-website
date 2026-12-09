import type { TagField, TagItem, TagProposalItem } from '../../components/TagAutocomplete'
import type { RoadmapCreateDto } from './types'

// Mirror the backend's @Size limits on roadmap and node descriptions.
export const MAX_DESCRIPTION = 100_000
export const MAX_SUBTITLE = 255

/** Sorts the picked tags into the request's per-field lists. */
export function toTagSelection(tags: TagItem[], proposals: TagProposalItem[]): NonNullable<RoadmapCreateDto['tagSelection']> {
  const ids = (field: TagField) => tags.filter((t) => t.field === field).map((t) => t.id)
  const institutions = ids('INSTITUTION')

  return {
    homeInstitutionId: institutions[0] ?? null,
    partnerInstitutionId: institutions[1] ?? null,
    institutionIds: institutions.length > 0 ? institutions : undefined,
    programIds: ids('PROGRAM').length > 0 ? ids('PROGRAM') : undefined,
    topicIds: ids('TOPIC').length > 0 ? ids('TOPIC') : undefined,
    subtopicIds: ids('SUBTOPIC').length > 0 ? ids('SUBTOPIC') : undefined,
    proposals,
  }
}
