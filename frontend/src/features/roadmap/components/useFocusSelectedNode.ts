import { useEffect, useState, type RefObject } from 'react'
import type { ReactFlowInstance } from '@xyflow/react'

import type { FlowNode } from './flowGraph'

const FOCUS_ZOOM = 1.1
const FOCUS_DURATION = 400

/**
 * Moves a board to the newly selected node. Returns the node whose panel should show: it follows
 * the selection once the board has moved there. Set it directly to open a panel without moving.
 */
export function useFocusSelectedNode(
  flow: Pick<ReactFlowInstance<FlowNode>, 'getNode' | 'setCenter'> | null,
  boardRef: RefObject<HTMLElement | null>,
  selectedId: string | null,
  initialId: string | null,
) {
  const [panelId, setPanelId] = useState(initialId)
  if (panelId !== null && panelId !== selectedId) setPanelId(null)

  useEffect(() => {
    const board = boardRef.current
    if (!selectedId || selectedId === panelId || !flow || !board) return
    const node = flow.getNode(selectedId)
    if (!node) return

    // Centre the node in the part of the board the panel will leave uncovered. These sizes
    // mirror .roadmap-overlay.
    const isSheet = window.matchMedia('(max-width: 640px)').matches
    const coveredX = isSheet ? 0 : Math.min(340, board.clientWidth * 0.33)
    const coveredY = isSheet ? board.clientHeight * 0.6 : 0
    const duration = window.matchMedia('(prefers-reduced-motion: reduce)').matches
      ? 0
      : FOCUS_DURATION

    let isStale = false
    let timer: number | undefined
    const moved = flow.setCenter(
      node.position.x + (node.measured?.width ?? 0) / 2 + coveredX / 2 / FOCUS_ZOOM,
      node.position.y + (node.measured?.height ?? 0) / 2 + coveredY / 2 / FOCUS_ZOOM,
      { zoom: FOCUS_ZOOM, duration },
    )
    // React Flow never resolves a move the user interrupts, so don't wait for it forever.
    const timedOut = new Promise((resolve) => {
      timer = window.setTimeout(resolve, duration + 100)
    })
    void Promise.race([moved, timedOut]).then(() => {
      if (!isStale) setPanelId(selectedId)
    })

    return () => {
      isStale = true
      window.clearTimeout(timer)
    }
  }, [selectedId, panelId, flow, boardRef])

  return [panelId, setPanelId] as const
}
