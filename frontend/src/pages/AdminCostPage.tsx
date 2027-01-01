import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, getAdminCosts } from '../api/client';
import { Layout, useSelectedRun } from '../components/Layout';
import { AdminCosts } from '../types/api';
import { costPurposeLabel, formatUsd } from '../utils/format';

export function AdminCostPage() {
  const { selectedRun, runKey } = useSelectedRun();
  const navigate = useNavigate();

  const [costs, setCosts] = useState<AdminCosts | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const fetchCosts = useCallback(
    async (isBackground: boolean) => {
      if (!isBackground) setLoading(true);
      setError(null);
      try {
        const res = await getAdminCosts(runKey);
        setCosts(res);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          setError(err.message);
        } else {
          setError('Could not load LLM cost data.');
        }
      } finally {
        if (!isBackground) setLoading(false);
      }
    },
    [runKey, navigate]
  );

  useEffect(() => {
    void fetchCosts(false);
  }, [fetchCosts]);

  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const id = window.setInterval(() => {
      void fetchCosts(true);
    }, 3000);
    return () => window.clearInterval(id);
  }, [isRunActive, fetchCosts]);

  const caseUrl = (caseId: string) =>
    `/cases/${encodeURIComponent(caseId)}${runKey ? `?run=${encodeURIComponent(runKey)}` : ''}`;

  return (
    <Layout title="Cost">
      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchCosts(false)}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !costs ? (
        <>
          <div className="skeleton-line lg" style={{ width: '58%' }} />
          <div className="panel b2-skeleton-stack" aria-label="Loading cost breakdown">
            {[1, 2, 3].map((i) => (
              <div key={i} className="b2-skeleton-row">
                <div className="skeleton-line" />
                <div className="skeleton-line" />
                <div className="skeleton-line" />
                <div className="skeleton-line" />
              </div>
            ))}
          </div>
        </>
      ) : costs ? (
        <>
          <p className="summary-sentence num">
            <strong>{formatUsd(costs.total)}</strong> total across{' '}
            <strong>
              {costs.calls} {costs.calls === 1 ? 'LLM call' : 'LLM calls'}
            </strong>
            . Average <strong>{formatUsd(costs.perCase)}</strong> per case.
          </p>

          {costs.calls === 0 ? (
            <div className="empty-box">
              <p>No LLM calls have been recorded in this run yet.</p>
            </div>
          ) : (
            <div className="cost-tables-grid">
              {/* By purpose */}
              <section className="panel" aria-label="Cost by purpose">
                <div className="table-section-head">
                  <h2 className="section-heading">By purpose</h2>
                </div>
                {costs.byPurpose.length === 0 ? (
                  <div style={{ padding: 'var(--space-5)', color: 'var(--ink-2)' }}>
                    No purpose breakdown recorded yet.
                  </div>
                ) : (
                  <>
                    <div className="data-table-wrap">
                      <table className="data-table">
                        <thead>
                          <tr>
                            <th scope="col">Purpose</th>
                            <th scope="col" className="col-num">
                              Calls
                            </th>
                            <th scope="col" className="col-num">
                              Cost
                            </th>
                          </tr>
                        </thead>
                        <tbody>
                          {costs.byPurpose.map((row) => (
                            <tr key={row.purpose}>
                              <td>{costPurposeLabel(row.purpose)}</td>
                              <td className="col-num num">{row.calls}</td>
                              <td className="col-num num" style={{ fontWeight: 600 }}>
                                {formatUsd(row.cost)}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>

                    <div className="data-mobile-list">
                      {costs.byPurpose.map((row) => (
                        <div key={row.purpose} className="data-mobile-item">
                          <div className="data-mobile-row">
                            <span style={{ fontWeight: 500 }}>
                              {costPurposeLabel(row.purpose)}
                            </span>
                            <strong className="num">{formatUsd(row.cost)}</strong>
                          </div>
                          <div className="countdown-muted num">
                            {row.calls} {row.calls === 1 ? 'call' : 'calls'}
                          </div>
                        </div>
                      ))}
                    </div>
                  </>
                )}
              </section>

              {/* By case */}
              <section className="panel" aria-label="Cost by case">
                <div className="table-section-head">
                  <h2 className="section-heading">By case</h2>
                </div>
                {costs.cases.length === 0 ? (
                  <div style={{ padding: 'var(--space-5)', color: 'var(--ink-2)' }}>
                    No per-case LLM costs recorded yet.
                  </div>
                ) : (
                  <>
                    <div className="data-table-wrap">
                      <table className="data-table">
                        <thead>
                          <tr>
                            <th scope="col">Case</th>
                            <th scope="col" className="col-num">
                              Calls
                            </th>
                            <th scope="col" className="col-num">
                              Cost
                            </th>
                          </tr>
                        </thead>
                        <tbody>
                          {costs.cases.map((row) => (
                            <tr key={row.id}>
                              <td>
                                <Link to={caseUrl(row.id)} className="mono">
                                  {row.id}
                                </Link>
                              </td>
                              <td className="col-num num">{row.calls}</td>
                              <td className="col-num num" style={{ fontWeight: 600 }}>
                                {formatUsd(row.cost)}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>

                    <div className="data-mobile-list">
                      {costs.cases.map((row) => (
                        <div key={row.id} className="data-mobile-item">
                          <div className="data-mobile-row">
                            <Link to={caseUrl(row.id)} className="mono">
                              {row.id}
                            </Link>
                            <strong className="num">{formatUsd(row.cost)}</strong>
                          </div>
                          <div className="countdown-muted num">
                            {row.calls} {row.calls === 1 ? 'call' : 'calls'}
                          </div>
                        </div>
                      ))}
                    </div>
                  </>
                )}
              </section>
            </div>
          )}
        </>
      ) : null}
    </Layout>
  );
}
