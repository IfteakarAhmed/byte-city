import { formatTk } from '../utils/format';

interface MoneyBarProps {
  reported: number;
  frozen: number;
  moving: number;
  cashedOut: number;
}

export function MoneyBar({ reported, frozen, moving, cashedOut }: MoneyBarProps) {
  const total = Math.max(reported, frozen + moving + cashedOut, 1);
  const notFrozen = Math.max(0, reported - frozen - moving - cashedOut);
  const frozenPct = (frozen / total) * 100;
  const movingPct = (moving / total) * 100;
  const lostPct = (cashedOut / total) * 100;

  return (
    <div className="money-bar-wrap">
      <div
        className="money-bar-track"
        role="img"
        aria-label={`Frozen ${formatTk(frozen)}, moving ${formatTk(moving)}, taken as cash ${formatTk(cashedOut)}${notFrozen > 0 ? `, not frozen ${formatTk(notFrozen)}` : ''} out of ${formatTk(reported)} reported`}
      >
        {frozen > 0 && <div className="money-bar-seg frozen" style={{ width: `${frozenPct}%` }} />}
        {moving > 0 && <div className="money-bar-seg moving" style={{ width: `${movingPct}%` }} />}
        {cashedOut > 0 && <div className="money-bar-seg lost" style={{ width: `${lostPct}%` }} />}
      </div>
      <div className="money-bar-legend num">
        <span className="money-bar-legend-item">
          <span className="legend-swatch frozen" aria-hidden="true" />
          Frozen {formatTk(frozen)}
        </span>
        <span className="money-bar-legend-item">
          <span className="legend-swatch moving" aria-hidden="true" />
          Moving {formatTk(moving)}
        </span>
        <span className="money-bar-legend-item">
          <span className="legend-swatch lost" aria-hidden="true" />
          Taken as cash {formatTk(cashedOut)}
        </span>
        {notFrozen > 0 && (
          <span className="money-bar-legend-item">
            <span className="legend-swatch rest" aria-hidden="true" />
            Not frozen {formatTk(notFrozen)}
          </span>
        )}
      </div>
    </div>
  );
}
