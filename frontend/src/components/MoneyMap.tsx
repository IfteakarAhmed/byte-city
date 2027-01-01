import { useMemo } from 'react';
import { MapEdge, MapNode, MoneyMapData } from '../types/api';
import { bankName, formatCityTime, formatTk } from '../utils/format';

interface MoneyMapProps {
  map: MoneyMapData;
  activeNodeId: string | null;
  pinnedNodeId: string | null;
  onHoverNode: (nodeId: string | null) => void;
  onTogglePin: (nodeId: string) => void;
  onClearPin: () => void;
}

interface FigureLine {
  text: string;
  color: string;
}

interface PositionedNode {
  node: MapNode;
  col: number;
  x: number;
  y: number;
  sentTotal: number;
  allOutgoingCash: boolean;
}

const BOX_W = 192;
const BOX_H = 132;
const COL_GAP = 86;
const ROW_GAP = 20;
const PAD_X = 8;
const PAD_Y = 16;

function truncate(str: string, max: number): string {
  if (str.length <= max) return str;
  return `${str.slice(0, max - 1)}…`;
}

function computeColumns(nodes: MapNode[], edges: MapEdge[]): Map<string, number> {
  const col = new Map<string, number>();
  for (const n of nodes) {
    col.set(n.id, 0);
  }

  for (let pass = 0; pass < nodes.length; pass++) {
    let changed = false;
    for (const e of edges) {
      const fromCol = col.get(e.from) ?? 0;
      const toCol = col.get(e.to) ?? 0;
      if (toCol < fromCol + 1) {
        col.set(e.to, fromCol + 1);
        changed = true;
      }
    }
    if (!changed) break;
  }

  const nonCashCols = nodes
    .filter((n) => n.role !== 'CASH')
    .map((n) => col.get(n.id) ?? 0);
  const maxNonCash = nonCashCols.length > 0 ? Math.max(...nonCashCols) : 0;

  for (const n of nodes) {
    if (n.role === 'CASH') {
      const cur = col.get(n.id) ?? 0;
      col.set(n.id, Math.max(cur, maxNonCash + 1));
    }
  }

  return col;
}

function getConnectedPath(
  focusId: string | null,
  edges: MapEdge[]
): { nodeIds: Set<string>; edgeKeys: Set<string> } {
  const nodeIds = new Set<string>();
  const edgeKeys = new Set<string>();
  if (!focusId) return { nodeIds, edgeKeys };

  nodeIds.add(focusId);

  const upQueue = [focusId];
  const upVisited = new Set([focusId]);
  while (upQueue.length > 0) {
    const cur = upQueue.shift()!;
    for (const e of edges) {
      if (e.to === cur) {
        edgeKeys.add(`${e.from}->${e.to}:${e.ref}`);
        nodeIds.add(e.from);
        if (!upVisited.has(e.from)) {
          upVisited.add(e.from);
          upQueue.push(e.from);
        }
      }
    }
  }

  const downQueue = [focusId];
  const downVisited = new Set([focusId]);
  while (downQueue.length > 0) {
    const cur = downQueue.shift()!;
    for (const e of edges) {
      if (e.from === cur) {
        edgeKeys.add(`${e.from}->${e.to}:${e.ref}`);
        nodeIds.add(e.to);
        if (!downVisited.has(e.to)) {
          downVisited.add(e.to);
          downQueue.push(e.to);
        }
      }
    }
  }

  return { nodeIds, edgeKeys };
}

function nodeFigures(node: MapNode, sentTotal: number, allOutgoingCash: boolean) {
  if (node.role === 'VICTIM') {
    const text = sentTotal > 0 ? `Sent ${formatTk(sentTotal)}` : 'Victim account';
    return {
      frozen: 0,
      moving: 0,
      gone: 0,
      lines: [{ text, color: '#14211F' }] as FigureLine[],
      summary: text,
    };
  }
  if (node.role === 'CASH') {
    const text = `Cash ${formatTk(node.received)}`;
    return {
      frozen: 0,
      moving: 0,
      gone: node.received,
      lines: [{ text, color: '#B3261E' }] as FigureLine[],
      summary: `Taken as cash · ${formatTk(node.received)}`,
    };
  }
  if (node.role === 'BYSTANDER') {
    const text = `Not frozen · ${formatTk(node.held)}`;
    return {
      frozen: 0,
      moving: 0,
      gone: 0,
      lines: [{ text, color: '#2B7A3F' }] as FigureLine[],
      summary: text,
    };
  }

  const frozen = Math.max(0, node.frozen);
  const moving = Math.max(0, node.held - node.frozen);
  const gone = Math.max(0, node.received - node.held);

  const lines: FigureLine[] = [];
  if (frozen > 0) {
    lines.push({ text: `Frozen ${formatTk(frozen)}`, color: '#1F5FBF' });
  }
  if (moving > 0) {
    lines.push({ text: `Moving ${formatTk(moving)}`, color: '#A85B00' });
  }
  if (gone > 0) {
    lines.push({
      text: allOutgoingCash ? `Cash out ${formatTk(gone)}` : `Forwarded ${formatTk(gone)}`,
      color: allOutgoingCash ? '#B3261E' : '#566461',
    });
  }
  if (lines.length === 0) {
    lines.push({ text: formatTk(node.received), color: '#14211F' });
  }

  return {
    frozen,
    moving,
    gone,
    lines: lines.slice(0, 2),
    summary: lines.map((l) => l.text).join(' · '),
  };
}

export function MoneyMap({
  map,
  activeNodeId,
  pinnedNodeId,
  onHoverNode,
  onTogglePin,
  onClearPin,
}: MoneyMapProps) {
  const layout = useMemo(() => {
    const colMap = computeColumns(map.nodes, map.edges);
    const byCol = new Map<number, MapNode[]>();

    for (const n of map.nodes) {
      const c = colMap.get(n.id) ?? 0;
      const list = byCol.get(c) ?? [];
      list.push(n);
      byCol.set(c, list);
    }

    const colIndices = [...byCol.keys()].sort((a, b) => a - b);
    const maxRows = Math.max(...colIndices.map((c) => byCol.get(c)!.length), 1);
    const totalInnerH = maxRows * BOX_H + (maxRows - 1) * ROW_GAP;
    const totalH = totalInnerH + PAD_Y * 2;
    const totalW =
      colIndices.length * BOX_W + Math.max(0, colIndices.length - 1) * COL_GAP + PAD_X * 2;

    const nodeLookup = new Map<string, MapNode>();
    for (const n of map.nodes) nodeLookup.set(n.id, n);

    const positioned = new Map<string, PositionedNode>();

    colIndices.forEach((colKey, visualColIdx) => {
      const colNodes = byCol.get(colKey)!;
      const colH = colNodes.length * BOX_H + (colNodes.length - 1) * ROW_GAP;
      const startY = PAD_Y + (totalInnerH - colH) / 2;
      const x = PAD_X + visualColIdx * (BOX_W + COL_GAP);

      colNodes.forEach((node, rowIdx) => {
        const y = startY + rowIdx * (BOX_H + ROW_GAP);
        const outgoing = map.edges.filter((e) => e.from === node.id);
        const sentTotal = outgoing.reduce((s, e) => s + e.amount, 0);
        const allOutgoingCash =
          outgoing.length > 0 && outgoing.every((e) => nodeLookup.get(e.to)?.role === 'CASH');

        positioned.set(node.id, {
          node,
          col: visualColIdx,
          x,
          y,
          sentTotal,
          allOutgoingCash,
        });
      });
    });

    const maxEdgeAmount = Math.max(...map.edges.map((e) => e.amount), 1);

    const orderedMobile: PositionedNode[] = [];
    for (const colKey of colIndices) {
      for (const n of byCol.get(colKey)!) {
        const p = positioned.get(n.id);
        if (p) orderedMobile.push(p);
      }
    }

    return { positioned, totalW, totalH, maxEdgeAmount, orderedMobile };
  }, [map]);

  const effectiveId = pinnedNodeId ?? activeNodeId;
  const { nodeIds: hlNodes, edgeKeys: hlEdges } = useMemo(
    () => getConnectedPath(effectiveId, map.edges),
    [effectiveId, map.edges]
  );
  const hasHighlight = effectiveId !== null;

  const activeNode = effectiveId ? layout.positioned.get(effectiveId)?.node ?? null : null;
  const activeEdges = useMemo(() => {
    if (!effectiveId) return [];
    return map.edges.filter((e) => e.from === effectiveId || e.to === effectiveId);
  }, [effectiveId, map.edges]);

  if (map.nodes.length === 0) {
    return (
      <section className="panel money-map-section" aria-label="Money map">
        <h2 className="section-heading">Money map</h2>
        <p className="side-muted">No transfer trail recorded for this case yet.</p>
      </section>
    );
  }

  return (
    <section className="panel money-map-section" aria-label="Money map">
      <div className="money-map-header">
        <h2 className="section-heading">Money map</h2>
        <div className="money-map-legend">
          <span className="money-map-legend-item">
            <span className="legend-swatch frozen" aria-hidden="true" />
            Frozen
          </span>
          <span className="money-map-legend-item">
            <span className="legend-swatch moving" aria-hidden="true" />
            Moving
          </span>
          <span className="money-map-legend-item">
            <span className="legend-swatch gone" aria-hidden="true" />
            Forwarded
          </span>
          <span className="money-map-legend-item">
            <span className="legend-swatch lost" aria-hidden="true" />
            Cash
          </span>
          <span className="money-map-legend-item">
            <span className="legend-swatch safe" aria-hidden="true" />
            Protected
          </span>
        </div>
      </div>

      {/* Desktop & tablet SVG Money Map — scales cleanly to fit width without clipping */}
      <div className="money-map-canvas">
        <svg
          className="money-map-svg"
          style={{ width: '100%', maxWidth: `${layout.totalW}px`, height: 'auto' }}
          viewBox={`0 0 ${layout.totalW} ${layout.totalH}`}
          role="group"
          aria-label="Account transfer flow diagram"
        >
          {/* Edges first so boxes sit crisply above line ends */}
          {map.edges.map((edge, idx) => {
            const from = layout.positioned.get(edge.from);
            const to = layout.positioned.get(edge.to);
            if (!from || !to) return null;

            const edgeKey = `${edge.from}->${edge.to}:${edge.ref}`;
            const isHighlighted = !hasHighlight || hlEdges.has(edgeKey);
            const isCashEdge = to.node.role === 'CASH';

            const x1 = from.x + BOX_W;
            const y1 = from.y + BOX_H / 2;
            const x2 = to.x - 2;
            const y2 = to.y + BOX_H / 2;
            const dx = Math.max(30, (x2 - x1) * 0.45);
            const pathD = `M ${x1} ${y1} C ${x1 + dx} ${y1}, ${x2 - dx} ${y2}, ${x2} ${y2}`;

            // Thickness proportional to transfer amount (2.5px to 10px)
            const strokeW = 2.5 + (edge.amount / layout.maxEdgeAmount) * 7.5;
            const strokeColor = isCashEdge
              ? '#B3261E'
              : hasHighlight && hlEdges.has(edgeKey)
                ? '#0B5D57'
                : '#83938F';

            const midX = 0.125 * x1 + 0.375 * (x1 + dx) + 0.375 * (x2 - dx) + 0.125 * x2;
            const midY = 0.125 * y1 + 0.375 * y1 + 0.375 * y2 + 0.125 * y2;

            const labelText = formatTk(edge.amount);
            const pillW = Math.max(70, labelText.length * 7.4 + 12);
            const pillH = 22;

            return (
              <g
                key={`${edgeKey}-${idx}`}
                className="map-edge-group"
                style={{ opacity: isHighlighted ? 1 : 0.2 }}
              >
                <path
                  d={pathD}
                  fill="none"
                  stroke={strokeColor}
                  strokeWidth={strokeW}
                  strokeLinecap="butt"
                />
                <polygon
                  points={`${x2 + 2},${y2} ${x2 - 7},${y2 - 5} ${x2 - 7},${y2 + 5}`}
                  fill={strokeColor}
                />
                <rect
                  x={midX - pillW / 2}
                  y={midY - pillH / 2}
                  width={pillW}
                  height={pillH}
                  rx={4}
                  fill="#FFFFFF"
                  stroke={isCashEdge ? 'rgba(179, 38, 30, 0.35)' : '#DCE3E0'}
                  strokeWidth={1}
                />
                <text
                  x={midX}
                  y={midY + 4.5}
                  textAnchor="middle"
                  fontSize="13.5"
                  fontWeight="600"
                  fill={isCashEdge ? '#B3261E' : '#14211F'}
                  style={{ fontVariantNumeric: 'tabular-nums' }}
                >
                  {labelText}
                </text>
              </g>
            );
          })}

          {/* Account Boxes */}
          {[...layout.positioned.values()].map((pos) => {
            const { node, x, y, sentTotal, allOutgoingCash } = pos;
            const isHighlighted = !hasHighlight || hlNodes.has(node.id);
            const isSelected = effectiveId === node.id;
            const isBystander = node.role === 'BYSTANDER';
            const isCash = node.role === 'CASH';
            const isVictim = node.role === 'VICTIM';

            const figures = nodeFigures(node, sentTotal, allOutgoingCash);
            const barW = BOX_W - 24;
            const barX = x + 12;
            const barY = y + 76;
            const barH = 8;

            const denom = Math.max(node.received, node.held, 1);
            const frozenW = figures.frozen > 0 ? Math.max(4, (figures.frozen / denom) * barW) : 0;
            const movingW = figures.moving > 0 ? Math.max(4, (figures.moving / denom) * barW) : 0;
            const goneW =
              figures.gone > 0
                ? Math.max(4, Math.min(barW - frozenW - movingW, (figures.gone / denom) * barW))
                : 0;

            const fillColor = isCash ? '#FDF2F2' : '#FFFFFF';
            const borderColor = isSelected
              ? '#0B5D57'
              : isBystander
                ? '#2B7A3F'
                : isCash
                  ? '#B3261E'
                  : '#DCE3E0';
            const borderWidth = isSelected || isBystander ? 2 : isCash ? 1.5 : 1;

            const roleBadgeText = isBystander
              ? 'Protected'
              : isCash
                ? 'Cash out'
                : isVictim
                  ? 'Victim'
                  : null;
            const roleBadgeBg = isBystander
              ? 'rgba(43, 122, 63, 0.12)'
              : isCash
                ? 'rgba(179, 38, 30, 0.12)'
                : '#EBF0EE';
            const roleBadgeColor = isBystander ? '#2B7A3F' : isCash ? '#B3261E' : '#566461';
            const roleBadgeW = roleBadgeText ? roleBadgeText.length * 6.9 + 12 : 0;

            return (
              <g
                key={node.id}
                className="map-node-group"
                role="button"
                tabIndex={0}
                aria-pressed={pinnedNodeId === node.id}
                aria-label={`${bankName(node.bank)} ${node.label}${node.owner ? `, ${node.owner}` : ''}. ${roleBadgeText ? `${roleBadgeText}. ` : ''}${figures.summary}`}
                style={{ opacity: isHighlighted ? 1 : 0.28 }}
                onMouseEnter={() => onHoverNode(node.id)}
                onMouseLeave={() => onHoverNode(null)}
                onFocus={() => onHoverNode(node.id)}
                onBlur={() => onHoverNode(null)}
                onClick={() => onTogglePin(node.id)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onTogglePin(node.id);
                  } else if (e.key === 'Escape') {
                    onClearPin();
                  }
                }}
              >
                <rect
                  className="map-node-focus-ring"
                  x={x - 3}
                  y={y - 3}
                  width={BOX_W + 6}
                  height={BOX_H + 6}
                  rx={8}
                  fill="none"
                  opacity={0}
                />

                <rect
                  x={x}
                  y={y}
                  width={BOX_W}
                  height={BOX_H}
                  rx={6}
                  fill={fillColor}
                  stroke={borderColor}
                  strokeWidth={borderWidth}
                />

                {/* Bank name */}
                <text
                  x={x + 12}
                  y={y + 24}
                  fontSize="14.5"
                  fontWeight="600"
                  fill={isCash ? '#B3261E' : '#14211F'}
                >
                  {truncate(bankName(node.bank), roleBadgeText ? 14 : 20)}
                </text>

                {/* Role badge (Protected / Cash out / Victim) */}
                {roleBadgeText && (
                  <g>
                    <rect
                      x={x + BOX_W - 10 - roleBadgeW}
                      y={y + 9}
                      width={roleBadgeW}
                      height={20}
                      rx={4}
                      fill={roleBadgeBg}
                    />
                    <text
                      x={x + BOX_W - 10 - roleBadgeW / 2}
                      y={y + 23}
                      textAnchor="middle"
                      fontSize="13"
                      fontWeight="500"
                      fill={roleBadgeColor}
                    >
                      {roleBadgeText}
                    </text>
                  </g>
                )}

                {/* Masked account ID (IBM Plex Mono) */}
                <text
                  x={x + 12}
                  y={y + 45}
                  fontSize="13.5"
                  fontWeight="500"
                  fill={isCash ? '#B3261E' : '#566461'}
                  style={{ fontFamily: 'var(--font-mono)' }}
                >
                  {isCash ? 'ATM / Agent' : node.label}
                </text>

                {/* Owner name (when visible to this bank) */}
                <text x={x + 12} y={y + 64} fontSize="13.5" fill="#566461">
                  {node.owner
                    ? truncate(node.owner, 21)
                    : isCash
                      ? 'Withdrawn'
                      : 'Other bank account'}
                </text>

                {/* Segmented bar */}
                <rect x={barX} y={barY} width={barW} height={barH} rx={3} fill="#EBF0EE" />
                {isVictim ? (
                  <rect x={barX} y={barY} width={barW} height={barH} rx={3} fill="#C7D1CE" />
                ) : isCash ? (
                  <rect x={barX} y={barY} width={barW} height={barH} rx={3} fill="#B3261E" />
                ) : isBystander ? (
                  <rect x={barX} y={barY} width={barW} height={barH} rx={3} fill="#2B7A3F" />
                ) : (
                  <>
                    {frozenW > 0 && (
                      <rect x={barX} y={barY} width={frozenW} height={barH} rx={2} fill="#1F5FBF" />
                    )}
                    {movingW > 0 && (
                      <rect
                        x={barX + frozenW}
                        y={barY}
                        width={movingW}
                        height={barH}
                        rx={2}
                        fill="#A85B00"
                      />
                    )}
                    {goneW > 0 && (
                      <rect
                        x={barX + frozenW + movingW}
                        y={barY}
                        width={goneW}
                        height={barH}
                        rx={2}
                        fill={allOutgoingCash ? '#B3261E' : '#B9C4C0'}
                      />
                    )}
                  </>
                )}

                {/* Stacked figure lines — never truncated */}
                {figures.lines.map((line, i) => (
                  <text
                    key={i}
                    x={x + 12}
                    y={y + 102 + i * 18}
                    fontSize="13.5"
                    fontWeight={i === 0 ? '600' : '500'}
                    fill={line.color}
                    style={{ fontVariantNumeric: 'tabular-nums' }}
                  >
                    {line.text}
                  </text>
                ))}
              </g>
            );
          })}
        </svg>
      </div>

      {/* Phone view: indented list */}
      <div className="money-map-mobile" aria-label="Account transfer flow list">
        {layout.orderedMobile.map((pos) => {
          const { node, col, sentTotal, allOutgoingCash } = pos;
          const incomingEdges = map.edges.filter((e) => e.to === node.id);
          const figures = nodeFigures(node, sentTotal, allOutgoingCash);
          const isHighlighted = !hasHighlight || hlNodes.has(node.id);
          const isSelected = effectiveId === node.id;
          const denom = Math.max(node.received, node.held, 1);

          return (
            <div
              key={node.id}
              className="map-mobile-item"
              style={{ paddingLeft: `${Math.min(col, 3) * 14}px` }}
            >
              {incomingEdges.map((edge) => (
                <div key={edge.ref} className="map-mobile-edge num">
                  <span>↳ {formatTk(edge.amount)}</span>
                  <span className="mono">{edge.ref}</span>
                  <span>{formatCityTime(edge.at)}</span>
                </div>
              ))}
              <button
                type="button"
                className={`map-mobile-card${node.role === 'BYSTANDER' ? ' bystander' : ''}${
                  node.role === 'CASH' ? ' cash' : ''
                }${isSelected ? ' active' : ''}${!isHighlighted ? ' dimmed' : ''}`}
                onClick={() => onTogglePin(node.id)}
              >
                <div className="map-mobile-top">
                  <span className="map-mobile-bank">{bankName(node.bank)}</span>
                  {node.role === 'BYSTANDER' && <span className="tag tag-safe">Protected</span>}
                  {node.role === 'CASH' && <span className="tag tag-lost">Cash out</span>}
                  {node.role === 'VICTIM' && <span className="tag tag-neutral">Victim</span>}
                </div>

                <div className="map-mobile-id-row">
                  <span className="mono">{node.role === 'CASH' ? 'ATM / Agent' : node.label}</span>
                  {node.owner && <span>{node.owner}</span>}
                </div>

                <div className="map-mobile-bar" aria-hidden="true">
                  {node.role === 'VICTIM' ? (
                    <div style={{ width: '100%', backgroundColor: '#C7D1CE' }} />
                  ) : node.role === 'CASH' ? (
                    <div style={{ width: '100%', backgroundColor: 'var(--lost)' }} />
                  ) : node.role === 'BYSTANDER' ? (
                    <div style={{ width: '100%', backgroundColor: 'var(--safe)' }} />
                  ) : (
                    <>
                      {figures.frozen > 0 && (
                        <div
                          style={{
                            width: `${(figures.frozen / denom) * 100}%`,
                            backgroundColor: 'var(--frozen)',
                          }}
                        />
                      )}
                      {figures.moving > 0 && (
                        <div
                          style={{
                            width: `${(figures.moving / denom) * 100}%`,
                            backgroundColor: 'var(--moving)',
                          }}
                        />
                      )}
                      {figures.gone > 0 && (
                        <div
                          style={{
                            width: `${(figures.gone / denom) * 100}%`,
                            backgroundColor: allOutgoingCash ? 'var(--lost)' : '#B9C4C0',
                          }}
                        />
                      )}
                    </>
                  )}
                </div>

                <div className="map-mobile-figures num">{figures.summary}</div>
              </button>
            </div>
          );
        })}
      </div>

      {/* Interactive selection & transfer reference readout */}
      <div className="money-map-status">
        {activeNode ? (
          <>
            <span>
              <strong>
                {bankName(activeNode.bank)} ({activeNode.label})
              </strong>
              {activeNode.owner ? ` · ${activeNode.owner}` : ''}
              {activeEdges.length > 0 && (
                <>
                  {' — '}
                  {activeEdges.map((e, i) => (
                    <span key={e.ref}>
                      {i > 0 ? ', ' : ''}
                      <span className="mono">{e.ref}</span> ({formatTk(e.amount)} at{' '}
                      {formatCityTime(e.at)})
                    </span>
                  ))}
                </>
              )}
            </span>
            {pinnedNodeId && (
              <button type="button" className="btn btn-link btn-small" onClick={onClearPin}>
                Clear selection
              </button>
            )}
          </>
        ) : (
          <span>
            Select an account to highlight its money trail and matching steps below.
          </span>
        )}
      </div>
    </section>
  );
}
