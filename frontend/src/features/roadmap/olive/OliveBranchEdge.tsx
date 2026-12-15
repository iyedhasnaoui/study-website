import { memo, useMemo, type CSSProperties } from 'react'
import { useInternalNode, useStore, type EdgeProps } from '@xyflow/react'

import { OLIVE_GATE_KNOT, OLIVE_MERGE_KNOT, OLIVE_TRUNK_ID, type OliveFlowEdge } from './oliveGraph'
import { branchCurve, branchWidth, leafCluster, leafPairs, olivePair, taperedOutline, twigCurve, type Obstacle } from './oliveBranchPath'

/** Distance between leaf pairs: wider near the trunk, tighter on the thin outer twigs. */
const spacingFor = (depth: number) => 38 - 14 * depth

/** Stable pick per edge, so the same branches carry olives on every render. */
const hashOf = (id: string) => [...id].reduce((sum, char) => sum + char.charCodeAt(0), 0)

/** Every card's box, so leaves and olives can stay off them. Rebuilt only when the nodes change. */
function useObstacles(): Obstacle[] {
  const lookup = useStore((state) => state.nodeLookup)
  return useMemo(
    () =>
      [...lookup.values()]
        .filter((node) => node.id !== OLIVE_TRUNK_ID && node.measured.width && node.measured.height)
        .map((node) => ({
          x: node.internals.positionAbsolute.x,
          y: node.internals.positionAbsolute.y,
          width: node.measured.width as number,
          height: node.measured.height as number,
        })),
    [lookup],
  )
}

/** A branch from one step up to the next, or a twig out to a note. Decorative: the cards carry the meaning. */
function OliveBranchEdgeComponent({ id, source, target, data }: EdgeProps<OliveFlowEdge>) {
  const sourceNode = useInternalNode(source)
  const targetNode = useInternalNode(target)
  const obstacles = useObstacles()
  const sw = sourceNode?.measured.width
  const sh = sourceNode?.measured.height
  const tw = targetNode?.measured.width
  const th = targetNode?.measured.height
  if (!sourceNode || !targetNode || !data || !sw || !sh || !tw || !th) return null

  const s = sourceNode.internals.positionAbsolute
  const t = targetNode.internals.positionAbsolute
  const isTwig = data.kind === 'twig'
  const right = data.side !== 'left'

  const curve = isTwig
    ? twigCurve(
        { x: right ? s.x + sw : s.x, y: s.y + Math.min(sh, th) / 2 },
        { x: right ? t.x : t.x + tw, y: t.y + th / 2 },
      )
    : branchCurve(
        { x: s.x + sw / 2, y: data.fromGate ? s.y - OLIVE_GATE_KNOT : s.y },
        { x: t.x + tw / 2, y: data.intoMerge ? t.y + th + OLIVE_MERGE_KNOT : t.y + th },
      )

  // Bark near the trunk, olive-green on the thin outer twigs.
  const depth = isTwig ? 1 : Math.min(1, Math.max(0, (data.targetRank - 1) / 3))
  // A branch that skips ranks is drawn lighter, so it doesn't dominate the short ones.
  const long = !isTwig && data.targetRank - data.sourceRank > 1
  const scale = long ? 0.7 : 1
  const outline = isTwig
    ? taperedOutline(curve, 2.5, 1.5)
    : taperedOutline(curve, Math.max(2.5, branchWidth(data.sourceRank) * scale), Math.max(2.5, branchWidth(data.targetRank) * scale))

  const spacing = spacingFor(depth) * (long ? 1.6 : 1)
  const leaves = leafPairs(curve, id, spacing, obstacles) + (isTwig ? '' : leafCluster(curve, id, obstacles))

  const hangsOlives = isTwig || data.optional || (depth > 0.6 && hashOf(id) % 2 === 0)
  const fruit = hangsOlives ? olivePair(curve, isTwig ? 0.55 : 0.72, obstacles) : null

  const classes = ['olive-branch', data.optional ? 'olive-branch--optional' : '', long ? 'olive-branch--long' : ''].filter(Boolean).join(' ')

  return (
    <g className={classes} style={{ '--depth': depth } as CSSProperties} aria-hidden="true">
      <path className="olive-branch__wood" d={outline} />
      {leaves ? <path className="olive-leaf" d={leaves} /> : null}
      {fruit && fruit.olives.length > 0 ? (
        <>
          <path className="olive-stem" d={fruit.stems} />
          {fruit.olives.map((olive, index) => (
            <ellipse key={index} className="olive-drupe" cx={olive.x} cy={olive.y} rx="3" ry="4.5" transform={`rotate(${olive.angle} ${olive.x} ${olive.y})`} />
          ))}
        </>
      ) : null}
    </g>
  )
}

export const OliveBranchEdge = memo(OliveBranchEdgeComponent)
