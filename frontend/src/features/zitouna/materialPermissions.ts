import type {LearningMaterial} from './types'

/** The author edits their own material (contributors only); a rejected one stays as it is. */
export function canEditMaterial(material: LearningMaterial, canContribute: boolean, userId: number | null | undefined): boolean {
    return canContribute && userId != null && userId === material.authorId && material.moderationStatus !== 'REJECTED'
}
