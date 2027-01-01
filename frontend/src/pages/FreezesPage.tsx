import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, getFreezes } from '../api/client';
import { Layout, useSelectedRun } from '../components/Layout';
import { FreezeStatusTag } from '../components/StateBadge';
import { useSession } from '../context/SessionContext';
import { FreezeListItem } from '../types/api';
import { computeCityCountdown, formatCityTime, formatTk } from '../utils/format';

export function FreezesPage() {
  const { runsFetchedAt } = useSession();
  const { selectedRun, runKey } = useSelectedRun();
  const navigate = useNavigate();

  const [freezes, setFreezes] = useState<FreezeListItem[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const fetchFreezes = useCallback(
    async (isBackground: boolean) => {
      if (!isBackground) setLoading(true);
      setError(null);
      try {
        const res = await getFreezes(runKey);
        setFreezes(res);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          if (err.status === 403 && err.code === 'PENDING') {
            navigate('/waiting', { replace: true });
            return;
          }
          if (err.status === 403 && err.code === 'SUSPENDED') {
            navigate('/suspended', { replace: true });
            return;
          }
          setError(err.message);
        } else {
          setError('Could not load freezes.');
        }
      } finally {
        if (!isBackground) setLoading(false);
      }
    },
    [runKey, navigate]
  );

  useEffect(() => {
    void fetchFreezes(false);
  }, [fetchFreezes]);

  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const pollId = window.setInterval(() => {
      void fetchFreezes(true);
    }, 3000);
    return () => window.clearInterval(pollId);
  }, [isRunActive, fetchFreezes]);

  // Tick every second so temporary freeze countdowns update smoothly
  useEffect(() => {
    if (!isRunActive) return;
    const tickId = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => window.clearInterval(tickId);
  }, [isRunActive]);

  const caseUrl = (caseId: string) =>
    `/cases/${encodeURIComponent(caseId)}${runKey ? `?run=${encodeURIComponent(runKey)}` : ''}`;

  const activeFreezes = (freezes ?? []).filter(
    (f) => f.status !== 'RELEASED' && f.status !== 'LAPSED'
  );
  const activeTotal = activeFreezes.reduce((s, f) => s + f.amount, 0);
  const tempActiveCount = activeFreezes.filter(
    (f) => f.kind === 'TEMPORARY' && f.status === 'ACTIVE'
  ).length;

  return (
    <Layout title="Freezes">
      {freezes && freezes.length > 0 && (
        <p className="summary-sentence num">
          <strong style={{ color: 'var(--frozen)' }}>{formatTk(activeTotal)}</strong> currently
          frozen at your bank across{' '}
          <strong>
            {activeFreezes.length} {activeFreezes.length === 1 ? 'freeze' : 'freezes'}
          </strong>
          {tempActiveCount > 0 && (
            <>
              {' · '}
              <strong style={{ color: 'var(--moving)' }}>{tempActiveCount} temporary</strong>{' '}
              awaiting confirmation
            </>
          )}
          .
        </p>
      )}

      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchFreezes(false)}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !freezes ? (
        <div className="panel b2-skeleton-stack" aria-label="Loading freezes">
          {[1, 2, 3].map((i) => (
            <div key={i} className="b2-skeleton-row">
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : freezes && freezes.length === 0 ? (
        <div className="empty-box">
          <p>No freezes have been placed for your bank in this run yet.</p>
        </div>
      ) : freezes ? (
        <div className="panel">
          <div className="data-table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Freeze</th>
                  <th scope="col">Case</th>
                  <th scope="col">Account</th>
                  <th scope="col" className="col-num">
                    Amount
                  </th>
                  <th scope="col">Type</th>
                  <th scope="col">Status</th>
                  <th scope="col">Countdown</th>
                  <th scope="col" className="col-num">
                    Placed
                  </th>
                </tr>
              </thead>
              <tbody>
                {freezes.map((f) => {
                  const cd =
                    f.kind === 'TEMPORARY' && f.status === 'ACTIVE'
                      ? computeCityCountdown(f.endsAt, selectedRun, runsFetchedAt, nowMs)
                      : null;
                  return (
                    <tr key={f.id}>
                      <td className="mono">{f.id}</td>
                      <td>
                        <Link to={caseUrl(f.caseId)} className="mono">
                          {f.caseId}
                        </Link>
                      </td>
                      <td className="mono">{f.account}</td>
                      <td
                        className="col-num num"
                        style={{
                          fontWeight: 600,
                          color:
                            f.status === 'ACTIVE' ||
                            f.status === 'STARTING' ||
                            f.status === 'UNDER_REVIEW'
                              ? 'var(--frozen)'
                              : 'var(--ink-2)',
                        }}
                      >
                        {formatTk(f.amount)}
                      </td>
                      <td>{f.kind === 'PERMANENT' ? 'Permanent' : 'Temporary'}</td>
                      <td>
                        <FreezeStatusTag status={f.status} />
                      </td>
                      <td className="num">
                        {cd ? (
                          <span className={cd.urgent ? 'countdown-urgent' : 'countdown-normal'}>
                            {cd.label}{' '}
                            <span className="countdown-muted">
                              · Ends {formatCityTime(f.endsAt)} unless confirmed
                            </span>
                          </span>
                        ) : f.kind === 'TEMPORARY' && f.endsAt ? (
                          <span className="countdown-muted">
                            Ends {formatCityTime(f.endsAt)} unless confirmed
                          </span>
                        ) : (
                          <span className="countdown-muted">—</span>
                        )}
                      </td>
                      <td className="col-num num countdown-muted">{formatCityTime(f.at)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="data-mobile-list">
            {freezes.map((f) => {
              const cd =
                f.kind === 'TEMPORARY' && f.status === 'ACTIVE'
                  ? computeCityCountdown(f.endsAt, selectedRun, runsFetchedAt, nowMs)
                  : null;
              return (
                <div key={f.id} className="data-mobile-item">
                  <div className="data-mobile-row">
                    <span className="mono" style={{ fontWeight: 500 }}>
                      {f.id} ·{' '}
                      <Link to={caseUrl(f.caseId)} className="mono">
                        {f.caseId}
                      </Link>
                    </span>
                    <FreezeStatusTag status={f.status} />
                  </div>
                  <div className="data-mobile-row num">
                    <strong
                      style={{
                        color:
                          f.status === 'ACTIVE' ||
                          f.status === 'STARTING' ||
                          f.status === 'UNDER_REVIEW'
                            ? 'var(--frozen)'
                            : 'var(--ink-2)',
                      }}
                    >
                      {formatTk(f.amount)}
                    </strong>
                    <span className="mono">{f.account}</span>
                  </div>
                  <div className="data-mobile-row num">
                    <span>{f.kind === 'PERMANENT' ? 'Permanent' : 'Temporary'}</span>
                    <span className="countdown-muted">Placed {formatCityTime(f.at)}</span>
                  </div>
                  {cd ? (
                    <div className={cd.urgent ? 'countdown-urgent num' : 'countdown-normal num'}>
                      {cd.label} · Ends {formatCityTime(f.endsAt)} unless confirmed
                    </div>
                  ) : f.kind === 'TEMPORARY' && f.endsAt ? (
                    <div className="countdown-muted num">
                      Ends {formatCityTime(f.endsAt)} unless confirmed
                    </div>
                  ) : null}
                </div>
              );
            })}
          </div>
        </div>
      ) : null}
    </Layout>
  );
}
