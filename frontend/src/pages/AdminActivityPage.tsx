import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, getAdminActivity } from '../api/client';
import { Layout, useSelectedRun } from '../components/Layout';
import { AdminActivityItem } from '../types/api';
import { bankName, formatCityTime } from '../utils/format';

function itemKey(item: AdminActivityItem): string {
  return `${item.at}|${item.caseId}|${item.bank}|${item.text}`;
}

export function AdminActivityPage() {
  const { selectedRun, runKey } = useSelectedRun();
  const navigate = useNavigate();

  const [items, setItems] = useState<AdminActivityItem[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const seenRef = useRef<Set<string>>(new Set());
  const initializedRef = useRef(false);
  const [newKeys, setNewKeys] = useState<Set<string>>(new Set());

  const fetchActivity = useCallback(
    async (isBackground: boolean) => {
      if (!isBackground) setLoading(true);
      setError(null);
      try {
        const list = await getAdminActivity(runKey);
        if (initializedRef.current) {
          const fresh = new Set<string>();
          for (const it of list) {
            const k = itemKey(it);
            if (!seenRef.current.has(k)) fresh.add(k);
          }
          if (fresh.size > 0) setNewKeys(fresh);
        }
        seenRef.current = new Set(list.map(itemKey));
        initializedRef.current = true;
        setItems(list);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          setError(err.message);
        } else {
          setError('Could not load activity.');
        }
      } finally {
        if (!isBackground) setLoading(false);
      }
    },
    [runKey, navigate]
  );

  useEffect(() => {
    initializedRef.current = false;
    seenRef.current = new Set();
    setNewKeys(new Set());
    void fetchActivity(false);
  }, [fetchActivity]);

  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const id = window.setInterval(() => {
      void fetchActivity(true);
    }, 3000);
    return () => window.clearInterval(id);
  }, [isRunActive, fetchActivity]);

  const caseUrl = (caseId: string) =>
    `/cases/${encodeURIComponent(caseId)}${runKey ? `?run=${encodeURIComponent(runKey)}` : ''}`;

  return (
    <Layout title="Activity">
      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchActivity(false)}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !items ? (
        <div className="panel b2-skeleton-stack" aria-label="Loading activity">
          {[1, 2, 3, 4, 5].map((i) => (
            <div key={i} className="b2-skeleton-row">
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : items && items.length === 0 ? (
        <div className="empty-box">
          <p>No activity recorded in this run yet. Live actions across all five banks will appear here.</p>
        </div>
      ) : items ? (
        <div className="panel">
          <div className="data-table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Time</th>
                  <th scope="col">Case</th>
                  <th scope="col">Bank</th>
                  <th scope="col">What happened</th>
                </tr>
              </thead>
              <tbody>
                {items.map((it) => {
                  const key = itemKey(it);
                  return (
                    <tr key={key} className={newKeys.has(key) ? 'row-enter' : undefined}>
                      <td className="num countdown-muted" style={{ whiteSpace: 'nowrap' }}>
                        {formatCityTime(it.at)}
                      </td>
                      <td style={{ whiteSpace: 'nowrap' }}>
                        <Link to={caseUrl(it.caseId)} className="mono">
                          {it.caseId}
                        </Link>
                      </td>
                      <td style={{ whiteSpace: 'nowrap' }}>
                        <span className="bank-chip" title={bankName(it.bank)}>
                          {it.bank}
                        </span>
                      </td>
                      <td>{it.text}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="data-mobile-list">
            {items.map((it) => {
              const key = itemKey(it);
              return (
                <div
                  key={key}
                  className={`data-mobile-item${newKeys.has(key) ? ' row-enter' : ''}`}
                >
                  <div className="data-mobile-row">
                    <span>
                      <Link to={caseUrl(it.caseId)} className="mono">
                        {it.caseId}
                      </Link>{' '}
                      <span className="bank-chip">{it.bank}</span>
                    </span>
                    <span className="num countdown-muted">{formatCityTime(it.at)}</span>
                  </div>
                  <div>{it.text}</div>
                </div>
              );
            })}
          </div>
        </div>
      ) : null}
    </Layout>
  );
}
