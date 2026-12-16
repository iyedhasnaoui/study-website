import { useCallback, useMemo } from 'react'

import type { TagItem } from '../../../components/TagAutocomplete'
import { RoadmapNodeLinkEditor, type LinkEditorWording, type SearchLinkCandidates } from '../../roadmap/components/RoadmapNodeLinkEditor'
import type { RoadmapNodeLink } from '../../roadmap/types'
import { getPostLinkCandidates } from '../api/forumApi'

interface PostLinksEditorProps {
  links: RoadmapNodeLink[]
  onChange: (links: RoadmapNodeLink[]) => void
  /** The tags picked in the form: the picker offers content sharing one of them. */
  tags: TagItem[]
  /** An existing post, kept out of its own results. */
  postId?: number
}

/** The "Links" part of the create and edit pages, like a roadmap step's links. */
export function PostLinksEditor({ links, onChange, tags, postId }: PostLinksEditorProps) {
  const tagKey = tags.map((tag) => tag.id).sort((a, b) => a - b).join(',')
  const search = useCallback<SearchLinkCandidates>(
    (params, signal) => getPostLinkCandidates({
      ...params,
      tagIds: tagKey ? tagKey.split(',').map(Number) : [],
      postId,
    }, signal),
    [postId, tagKey],
  )
  const wording = useMemo<LinkEditorWording>(() => ({
    owner: 'post',
    insideHint: "published content with the post's tags",
    tagFilterLabel: "Only content sharing this post's tags",
    noTagResults: tagKey
      ? 'Nothing found with these tags. Untick the box to search everything.'
      : 'Pick tags for the post first, or untick the box to search everything.',
  }), [tagKey])

  return <RoadmapNodeLinkEditor links={links} onChange={onChange} search={search} wording={wording} />
}
