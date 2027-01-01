import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, getAdminHealth } from '../api/client';
import { Layout, useSelectedRun } from '../components/Layout';
import { AdminHealth, FailureState } from '../types/api';
import { bankName, failureStateLabel, formatCityTime } from '../utils/format';

function FailureStateTag({ state }: { state: FailureState }) {
  const tone = state === 'FAILED' ? 'tag-lost' : 'tag-neutral';
  return <span className={`tag ${tone}`}>{failureStateLabel(state)}</span>;
}

export function AdminFailuresPage() {
  const { selectedRun, runKey } = useSelectedRun();
  const navigate = useNavigate();

  const [health, setHealth] = useState<AdminHealth | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const fetchHealth = useCallback(
    async (isBackground: boolean) => {
      if (!isBackground) setLoading(true);
      setError(null);
      try {
        const res = await getAdminHealth(runKey);
        setHealth(res);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          setError(err.message);
        } else {
          setError('Could not load failure and recovery data.');
        }
      } finally {
        if (!isBackground) setLoading(false);
      }
    },
    [runKey, navigate]
  );

  useEffect(() => {
    void fetchHealth(false);
  }, [fetchHealth]);

  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const id = window.setInterval(() => {
      void fetchHealth(true);
    }, 3000);
    return () => window.clearInterval(id);
  }, [isRunActive, fetchHealth]);

  const caseUrl = (caseId: string) =>
    `/cases/${encodeURIComponent(caseId)}${runKey ? `?run=${encodeURIComponent(runKey)}` : ''}`;

  return (
    <Layout title="Failures">
      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchHealth(false)}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !health ? (
        <>
          <div className="skeleton-line lg" style={{ width: '78%' }} />
          <div className="panel b2-skeleton-stack" aria-label="Loading failures">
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
      ) : health ? (
        <>
          <p className="summary-sentence num">
            <strong>{health.duplicatesIgnored}</strong> repeated{' '}
            {health.duplicatesIgnored === 1 ? 'event' : 'events'} ignored.{' '}
            <strong>{health.eventsRecovered}</strong> missed{' '}
            {health.eventsRecovered === 1 ? 'event' : 'events'} recovered.{' '}
            <strong>{health.unknownResolved}</strong> unanswered{' '}
            {health.unknownResolved === 1 ? 'request' : 'requests'} found, none sent twice.{' '}
            <strong>{health.bankDownRetries}</strong>{' '}
            {health.bankDownRetries === 1 ? 'retry' : 'retries'} after bank downtime,{' '}
            <strong>{health.restarts}</strong>{' '}
            {health.restarts === 1 ? 'restart' : 'restarts'}.
          </p>

          {health.failures.length === 0 ? (
            <div className="empty-box">
              <p>No failures or recovery incidents recorded in this run.</p>
            </div>
          ) : (
            <div className="panel">
              <div className="data-table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th scope="col">Time</th>
                      <th scope="col">Case</th>
                      <th scope="col">Bank</th>
                      <th scope="col">What happened</th>
                      <th scope="col">State</th>
                      <th scope="col">What the system did</th>
                    </tr>
                  </thead>
                  <tbody>
                    {health.failures.map((f, idx) => (
                      <tr key={`${f.at}-${f.caseId}-${idx}`}>
                        <td className="num countdown-muted" style={{ whiteSpace: 'nowrap' }}>
                          {formatCityTime(f.at)}
                        </td>
                        <td style={{ whiteSpace: 'nowrap' }}>
                          <Link to={caseUrl(f.caseId)} className="mono">
                            {f.caseId}
                          </Link>
                        </td>
                        <td style={{ whiteSpace: 'nowrap' }}>
                          <span className="bank-chip" title={bankName(f.bank)}>
                            {f.bank}
                          </span>
                        </td>
                        <td>{f.what}</td>
                        <td>
                          <FailureStateTag state={f.state} />
                        </td>
                        <td style={{ color: 'var(--ink-2)' }}>{f.next}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="data-mobile-list">
                {health.failures.map((f, idx) => (
                  <div key={`${f.at}-${f.caseId}-${idx}`} className="data-mobile-item">
                    <div className="data-mobile-row">
                      <span>
                        <Link to={caseUrl(f.caseId)} className="mono">
                          {f.caseId}
                        </Link>{' '}
                        <span className="bank-chip">{f.bank}</span>
                      </span>
                      <FailureStateTag state={f.state} />
                    </div>
                    <div style={{ fontWeight: 500 }}>{f.what}</div>
                    <div style={{ fontSize: 'var(--text-small)', color: 'var(--ink-2)' }}>
                      {f.next}
                    </div>
                    <div className="num countdown-muted">{formatCityTime(f.at)}</div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </>
      ) : null}
    </Layout>
  );
}
