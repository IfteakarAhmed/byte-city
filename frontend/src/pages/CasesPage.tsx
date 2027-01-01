import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError, getCases } from '../api/client';
import { Layout, useSelectedRun } from '../components/Layout';
import { MoneyBar } from '../components/MoneyBar';
import { CaseOutcomeTag, CaseStatusTag } from '../components/StateBadge';
import { CaseListItem, CasesResponse, CaseView } from '../types/api';
import { bankName, formatCityTime, formatNumber, formatTk } from '../utils/format';

const VIEWS: { id: CaseView; label: string }[] = [
  { id: 'all', label: 'All' },
  { id: 'urgent', label: 'Urgent' },
  { id: 'unsure', label: 'Unsure' },
  { id: 'open', label: 'Open' },
  { id: 'closed', label: 'Closed' },
];

function isValidView(v: string | null): v is CaseView {
  return v === 'all' || v === 'urgent' || v === 'unsure' || v === 'open' || v === 'closed';
}

function sortCases(list: CaseListItem[]): CaseListItem[] {
  return [...list].sort((a, b) => {
    if (a.urgent !== b.urgent) return a.urgent ? -1 : 1;
    if (a.unsure !== b.unsure) return a.unsure ? -1 : 1;
    return new Date(b.lastStepAt).getTime() - new Date(a.lastStepAt).getTime();
  });
}

function emptyMessageForView(view: CaseView): string {
  switch (view) {
    case 'urgent':
      return 'No urgent cases right now. Cases appear here when stolen money is still moving or a temporary freeze ends within 10 city minutes.';
    case 'unsure':
      return 'No unsure cases right now. Cases appear here when a decision scores Medium or facts disagree.';
    case 'open':
      return 'No open cases in this run.';
    case 'closed':
      return 'No closed cases in this run yet.';
    default:
      return 'No cases have been opened in this run yet. Reported thefts and release requests will appear here automatically.';
  }
}

export function CasesPage() {
  const { selectedRun, runKey } = useSelectedRun();
  const [searchParams, setSearchParams] = useSearchParams();
  const navigate = useNavigate();

  const rawView = searchParams.get('view');
  const view: CaseView = isValidView(rawView) ? rawView : 'all';

  const [data, setData] = useState<CasesResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const seenIdsRef = useRef<Set<string>>(new Set());
  const [newIds, setNewIds] = useState<Set<string>>(new Set());
  const initializedRef = useRef(false);

  const fetchCases = useCallback(
    async (isBackground: boolean) => {
      if (!isBackground) {
        setLoading(true);
      }
      setError(null);
      try {
        const res = await getCases(runKey, 'all');
        const sorted = sortCases(res.cases);

        if (initializedRef.current) {
          const fresh = new Set<string>();
          for (const c of sorted) {
            if (!seenIdsRef.current.has(c.id)) fresh.add(c.id);
          }
          if (fresh.size > 0) setNewIds(fresh);
        }
        seenIdsRef.current = new Set(sorted.map((c) => c.id));
        initializedRef.current = true;

        setData({ summary: res.summary, cases: sorted });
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
          setError('Could not load cases.');
        }
      } finally {
        if (!isBackground) {
          setLoading(false);
        }
      }
    },
    [runKey, navigate]
  );

  useEffect(() => {
    initializedRef.current = false;
    seenIdsRef.current = new Set();
    setNewIds(new Set());
    void fetchCases(false);
  }, [fetchCases]);

  // Poll every 3 seconds while the selected run is active
  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const id = window.setInterval(() => {
      void fetchCases(true);
    }, 3000);
    return () => window.clearInterval(id);
  }, [isRunActive, fetchCases]);

  const setView = (nextView: CaseView) => {
    const next = new URLSearchParams(searchParams);
    if (nextView === 'all') {
      next.delete('view');
    } else {
      next.set('view', nextView);
    }
    setSearchParams(next, { replace: false });
  };

  const caseUrl = (id: string) => {
    const next = new URLSearchParams();
    if (runKey) next.set('run', runKey);
    if (view !== 'all') next.set('view', view);
    const qs = next.toString();
    return `/cases/${encodeURIComponent(id)}${qs ? `?${qs}` : ''}`;
  };

  const summary = data?.summary;
  const allCases = data?.cases ?? [];

  const counts = useMemo<Record<CaseView, number>>(
    () => ({
      all: allCases.length,
      urgent: allCases.filter((c) => c.urgent).length,
      unsure: allCases.filter((c) => c.unsure).length,
      open: allCases.filter((c) => c.status !== 'CLOSED').length,
      closed: allCases.filter((c) => c.status === 'CLOSED').length,
    }),
    [allCases]
  );

  const urgentCases = useMemo(() => allCases.filter((c) => c.urgent), [allCases]);
  const topUrgent = urgentCases[0] ?? null;

  const visibleCases = useMemo(() => {
    if (view === 'urgent') return urgentCases;
    if (view === 'unsure') return allCases.filter((c) => c.unsure);
    if (view === 'open') return allCases.filter((c) => c.status !== 'CLOSED');
    if (view === 'closed') return allCases.filter((c) => c.status === 'CLOSED');
    return allCases;
  }, [allCases, urgentCases, view]);

  const movingForBar = useMemo(
    () => allCases.reduce((sum, c) => sum + c.moving, 0),
    [allCases]
  );

  const countForView = (v: CaseView): number | null => {
    if (!data) return null;
    return counts[v];
  };

  return (
    <Layout title="Cases">
      {/* Summary line + thin horizontal money bar */}
      {loading && !data ? (
        <section className="cases-summary" aria-label="Loading summary">
          <div className="skeleton-line lg" style={{ width: '72%' }} />
          <div className="skeleton-line sm" style={{ width: '100%', height: '10px' }} />
        </section>
      ) : summary ? (
        <section className="cases-summary" aria-label="Run money summary">
          <p className="cases-summary-line num">
            <strong>{formatTk(summary.reported)}</strong> reported.{' '}
            <strong className="cases-summary-frozen">{formatNumber(summary.frozen)}</strong> frozen.{' '}
            <strong className="cases-summary-lost">{formatNumber(summary.cashedOut)}</strong> taken
            as cash.{' '}
            <strong className="cases-summary-safe">{summary.protectedCount}</strong>{' '}
            {summary.protectedCount === 1 ? 'person' : 'people'} protected from a wrong freeze.
          </p>
          <MoneyBar
            reported={summary.reported}
            frozen={summary.frozen}
            moving={movingForBar}
            cashedOut={summary.cashedOut}
          />
        </section>
      ) : null}

      {/* Tabs */}
      <div className="cases-tabs" role="tablist" aria-label="Case views">
        {VIEWS.map((tab) => {
          const count = countForView(tab.id);
          const isActive = view === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={isActive}
              className={`cases-tab${isActive ? ' active' : ''}`}
              onClick={() => setView(tab.id)}
            >
              <span>{tab.label}</span>
              {count !== null && (
                <span
                  className={`cases-tab-count num${
                    tab.id === 'urgent' && count > 0 ? ' urgent-count' : ''
                  }`}
                >
                  {count}
                </span>
              )}
            </button>
          );
        })}
      </div>

      {/* Tab explanation for Urgent / Unsure */}
      {view === 'urgent' && (
        <p className="cases-tab-note">
          Money is still moving, or a temporary freeze ends within 10 city minutes.
        </p>
      )}
      {view === 'unsure' && (
        <p className="cases-tab-note">
          The score was Medium, or the facts disagreed.
        </p>
      )}

      {/* Attention callout above the table when urgent cases exist */}
      {topUrgent && (
        <div className="info-banner">
          <span>
            <strong>Needs attention now:</strong>{' '}
            <Link to={caseUrl(topUrgent.id)}>
              <span className="mono">{topUrgent.id}</span>, {topUrgent.lastStep}
            </Link>
            {urgentCases.length > 1 && (
              <span className="countdown-muted"> (+{urgentCases.length - 1} more)</span>
            )}
          </span>
        </div>
      )}

      {/* Error */}
      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchCases(false)}
          >
            Retry
          </button>
        </div>
      )}

      {/* Loading skeleton */}
      {loading && !data ? (
        <div className="panel skeleton-stack" aria-label="Loading cases">
          {[1, 2, 3, 4].map((i) => (
            <div key={i} className="skeleton-row">
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : data && visibleCases.length === 0 ? (
        <div className="empty-box">
          <p>{emptyMessageForView(view)}</p>
        </div>
      ) : data ? (
        <div className="panel">
          {/* Desktop table */}
          <div className="cases-table-wrap">
            <table className="cases-table">
              <thead>
                <tr>
                  <th scope="col">Case</th>
                  <th scope="col">What happened</th>
                  <th scope="col" className="col-num">
                    Frozen of reported
                  </th>
                  <th scope="col">Banks</th>
                  <th scope="col">Last step</th>
                  <th scope="col" className="col-num">
                    Time
                  </th>
                </tr>
              </thead>
              <tbody>
                {visibleCases.map((c) => {
                  const href = caseUrl(c.id);
                  const isNew = newIds.has(c.id);
                  return (
                    <tr
                      key={c.id}
                      className={`cases-row${isNew ? ' row-enter' : ''}`}
                      onClick={(e) => {
                        const target = e.target as HTMLElement;
                        if (target.closest('a, button')) return;
                        navigate(href);
                      }}
                    >
                      <td className="case-id-cell">
                        <Link to={href} className="case-id-link">
                          {c.id}
                        </Link>
                        <div className="case-flags">
                          {c.urgent && <span className="tag tag-moving">Urgent</span>}
                          {c.unsure && <span className="tag tag-neutral">Unsure</span>}
                        </div>
                      </td>

                      <td>
                        <div className="case-what-title">{c.title}</div>
                        <div className="case-what-meta">
                          <CaseStatusTag status={c.status} />
                          {c.outcome && <CaseOutcomeTag outcome={c.outcome} />}
                        </div>
                      </td>

                      <td className="col-num num">
                        <span
                          className={`case-amount-primary${c.frozen > 0 ? ' has-frozen' : ''}`}
                        >
                          {formatTk(c.frozen)}
                        </span>
                        <span className="case-amount-secondary">of {formatTk(c.reported)}</span>
                        {c.moving > 0 && (
                          <span className="case-amount-moving">{formatTk(c.moving)} moving</span>
                        )}
                        {c.cashedOut > 0 && (
                          <span className="case-amount-lost">{formatTk(c.cashedOut)} cash</span>
                        )}
                      </td>

                      <td>
                        <div className="case-banks">
                          {c.banks.map((b) => (
                            <span key={b} className="bank-chip" title={bankName(b)}>
                              {b}
                            </span>
                          ))}
                        </div>
                      </td>

                      <td>
                        <div className="case-last-step">{c.lastStep}</div>
                      </td>

                      <td className="col-num num case-time">{formatCityTime(c.lastStepAt)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          {/* Mobile list under 900px */}
          <div className="cases-mobile-list">
            {data.cases.map((c) => {
              const href = caseUrl(c.id);
              const isNew = newIds.has(c.id);
              return (
                <Link
                  key={c.id}
                  to={href}
                  className={`case-mobile-item${isNew ? ' row-enter' : ''}`}
                >
                  <div className="case-mobile-top">
                    <span className="case-id-link">{c.id}</span>
                    <div className="case-mobile-tags">
                      {c.urgent && <span className="tag tag-moving">Urgent</span>}
                      {c.unsure && <span className="tag tag-neutral">Unsure</span>}
                      <CaseStatusTag status={c.status} />
                      {c.outcome && <CaseOutcomeTag outcome={c.outcome} />}
                    </div>
                  </div>

                  <div className="case-what-title">{c.title}</div>

                  <div className="case-mobile-amounts num">
                    <span className={`case-amount-primary${c.frozen > 0 ? ' has-frozen' : ''}`}>
                      {formatTk(c.frozen)} frozen
                    </span>
                    <span>of {formatTk(c.reported)}</span>
                    {c.moving > 0 && (
                      <span className="case-amount-moving">{formatTk(c.moving)} moving</span>
                    )}
                    {c.cashedOut > 0 && (
                      <span className="case-amount-lost">{formatTk(c.cashedOut)} cash</span>
                    )}
                  </div>

                  <div className="case-last-step">{c.lastStep}</div>

                  <div className="case-mobile-footer">
                    <div className="case-banks">
                      {c.banks.map((b) => (
                        <span key={b} className="bank-chip">
                          {b}
                        </span>
                      ))}
                    </div>
                    <span className="num">{formatCityTime(c.lastStepAt)}</span>
                  </div>
                </Link>
              );
            })}
          </div>
        </div>
      ) : null}
    </Layout>
  );
}
