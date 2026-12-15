import { nodeId } from '../features/roadmap/components/flowGraph'
import { toOliveFlow, OLIVE_CROWN_ID, type OliveFlowEdge } from '../features/roadmap/olive/oliveGraph'
import { oliveLayout, type OliveLayout } from '../features/roadmap/olive/oliveLayout'
import type { OliveCrownNode } from '../features/roadmap/olive/OliveCrown'
import type { RoadmapGraphResponseDto, RoadmapNodeType } from '../features/roadmap/types'

/** [name, type, stored x] per node and [from, to] per edge; names become numeric ids in order. */
export function graphOf(nodes: [string, RoadmapNodeType, number?][], edges: [string, string][], roadmapId = 1): RoadmapGraphResponseDto {
  const id = new Map(nodes.map(([name], i) => [name, i + 1]))
  return {
    roadmapId,
    title: 'x',
    description: null,
    authorId: null,
    authorUsername: null,
    createdAt: null,
    updatedAt: null,
    advisories: [],
    tags: [],
    nodes: nodes.map(([name, nodeType, x], i) => ({
      id: i + 1, roadmapId, title: `Step ${name}`, description: null, content: null, nodeType, positionX: x ?? 0, positionY: 0, gate: false, linkedRoadmapId: null,
    })),
    edges: edges.map(([a, b], i) => ({ id: i + 1, roadmapId, sourceNodeId: id.get(a) as number, targetNodeId: id.get(b) as number })),
  }
}

/** The same layout `toOliveFlow` computes, for card boxes. */
export function layoutOf(graph: RoadmapGraphResponseDto): OliveLayout {
  return oliveLayout(
    graph.nodes.map((n) => ({
      id: nodeId(n.id), nodeType: n.nodeType, positionX: n.positionX,
      text: { title: n.title, description: n.description, gate: n.gate, hasLink: n.linkedRoadmapId != null },
    })),
    graph.edges.map((e) => ({ source: nodeId(e.sourceNodeId), target: nodeId(e.targetNodeId) })),
  )
}

export function flowOf(graph: RoadmapGraphResponseDto) {
  const flow = toOliveFlow(graph)
  const crown = flow.nodes.find((n) => n.id === OLIVE_CROWN_ID) as OliveCrownNode | undefined
  return { ...flow, crown, decor: crown?.data.decor, edges: flow.edges as OliveFlowEdge[], layout: layoutOf(graph) }
}

const chainEdges = (names: string[]): [string, string][] => names.slice(1).map((n, i) => [names[i], n])

export const cases: Record<string, () => RoadmapGraphResponseDto> = {
  two: () => graphOf([['r', 'ROOT'], ['a', 'PRIMARY']], [['r', 'a']]),
  twoFork: () => graphOf([['r', 'ROOT'], ['a', 'PRIMARY', -100], ['b', 'PRIMARY', 100]], [['r', 'a'], ['r', 'b']]),
  chain22: () => {
    const names = ['r', ...Array.from({ length: 22 }, (_, i) => `c${i + 1}`)]
    return graphOf(names.map((n, i) => [n, i === 0 ? 'ROOT' : 'PRIMARY']), chainEdges(names))
  },
  fork3: () =>
    graphOf(
      [['r', 'ROOT'], ['a', 'PRIMARY', -200], ['b', 'PRIMARY', 0], ['c', 'PRIMARY', 200], ['m', 'PRIMARY'], ['t', 'PRIMARY']],
      [['r', 'a'], ['r', 'b'], ['r', 'c'], ['a', 'm'], ['b', 'm'], ['c', 'm'], ['m', 't']],
    ),
  mixed25: () => {
    const nodes: [string, RoadmapNodeType, number?][] = [['r', 'ROOT']]
    const edges: [string, string][] = []
    const types: RoadmapNodeType[] = ['NOTE', 'SECONDARY', 'OPTIONAL']
    for (let i = 1; i <= 6; i++) {
      nodes.push([`c${i}`, 'PRIMARY'])
      edges.push([i === 1 ? 'r' : `c${i - 1}`, `c${i}`])
      for (let j = 0; j < 3; j++) {
        nodes.push([`s${i}${j}`, types[j], j * 10 - 10])
        edges.push([`c${i}`, `s${i}${j}`])
      }
    }
    return graphOf(nodes.slice(0, 25), edges.filter(([a, b]) => nodes.slice(0, 25).some(([n]) => n === a) && nodes.slice(0, 25).some(([n]) => n === b)))
  },
  sides7: () => {
    const nodes: [string, RoadmapNodeType, number?][] = [['r', 'ROOT'], ['c1', 'PRIMARY'], ['c2', 'PRIMARY']]
    const edges: [string, string][] = [['r', 'c1'], ['c1', 'c2']]
    for (let i = 0; i < 7; i++) {
      nodes.push([`s${i}`, i % 2 ? 'NOTE' : 'SECONDARY', i * 10 - 30])
      edges.push(['c1', `s${i}`])
    }
    return graphOf(nodes, edges)
  },
}
