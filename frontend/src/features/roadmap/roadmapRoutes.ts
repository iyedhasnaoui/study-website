export type RoadmapRoute =
  | { name: 'create' }
  | { name: 'detail'; roadmapId: number }
  | { name: 'edit'; roadmapId: number }
  | { name: 'node'; roadmapId: number; nodeId: number }

export const ROADMAP_CREATE_HASH = '#zitouna/roadmaps/new'

export function getRoadmapRouteFromHash(hash: string): RoadmapRoute | null {
  if (hash === ROADMAP_CREATE_HASH) {
    return { name: 'create' }
  }

  const roadmapDetailMatch = hash.match(/^#zitouna\/roadmaps\/(\d+)$/)
  if (roadmapDetailMatch) {
    return { name: 'detail', roadmapId: Number(roadmapDetailMatch[1]) }
  }

  const roadmapEditMatch = hash.match(/^#zitouna\/roadmaps\/(\d+)\/edit$/)
  if (roadmapEditMatch) {
    return { name: 'edit', roadmapId: Number(roadmapEditMatch[1]) }
  }

  const nodeDetailMatch = hash.match(/^#zitouna\/roadmaps\/(\d+)\/nodes\/(-?\d+)$/)
  if (nodeDetailMatch) {
    return {
      name: 'node',
      roadmapId: Number(nodeDetailMatch[1]),
      nodeId: Number(nodeDetailMatch[2]),
    }
  }

  return null
}

export function getRoadmapHash(route: RoadmapRoute): string {
  switch (route.name) {
    case 'create':
      return ROADMAP_CREATE_HASH
    case 'detail':
      return `#zitouna/roadmaps/${route.roadmapId}`
    case 'edit':
      return `#zitouna/roadmaps/${route.roadmapId}/edit`
    case 'node':
      return `#zitouna/roadmaps/${route.roadmapId}/nodes/${route.nodeId}`
  }
}

export const UNSAVED_MESSAGE = 'You have unsaved changes. Leave this roadmap anyway?'
