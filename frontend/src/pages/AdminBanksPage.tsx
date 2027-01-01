import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError, approveBank, getAdminBanks, suspendBank } from '../api/client';
import { Layout } from '../components/Layout';
import { AdminBank, BankCode } from '../types/api';
import { adminBankStatusLabel, formatCityDateTime } from '../utils/format';
import { useFocusTrap } from '../utils/useFocusTrap';

export function AdminBanksPage() {
  const navigate = useNavigate();

  const [banks, setBanks] = useState<AdminBank[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyBank, setBusyBank] = useState<BankCode | null>(null);
  const [confirmSuspend, setConfirmSuspend] = useState<AdminBank | null>(null);
  const dialogRef = useRef<HTMLDivElement | null>(null);

  const closeSuspendDialog = useCallback(() => {
    if (!busyBank) setConfirmSuspend(null);
  }, [busyBank]);

  useFocusTrap(confirmSuspend !== null, dialogRef, closeSuspendDialog);

  const fetchBanks = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await getAdminBanks();
      setBanks(list);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
          navigate('/signin', { replace: true });
          return;
        }
        setError(err.message);
      } else {
        setError('Could not load banks.');
      }
    } finally {
      setLoading(false);
    }
  }, [navigate]);

  useEffect(() => {
    void fetchBanks();
  }, [fetchBanks]);

  const handleApprove = async (bank: BankCode) => {
    setBusyBank(bank);
    setError(null);
    try {
      const updated = await approveBank(bank);
      setBanks((prev) => (prev ? prev.map((b) => (b.bank === bank ? updated : b)) : prev));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not approve bank.');
    } finally {
      setBusyBank(null);
    }
  };

  const handleConfirmSuspend = async () => {
    if (!confirmSuspend) return;
    const bank = confirmSuspend.bank;
    setBusyBank(bank);
    setError(null);
    try {
      const updated = await suspendBank(bank);
      setBanks((prev) => (prev ? prev.map((b) => (b.bank === bank ? updated : b)) : prev));
      setConfirmSuspend(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not suspend bank.');
    } finally {
      setBusyBank(null);
    }
  };

  return (
    <Layout title="Banks">
      {error && (
        <div className="error-box" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="btn btn-secondary btn-small"
            onClick={() => void fetchBanks()}
          >
            Retry
          </button>
        </div>
      )}

      {loading && !banks ? (
        <div className="panel b2-skeleton-stack" aria-label="Loading banks">
          {[1, 2, 3, 4, 5].map((i) => (
            <div key={i} className="b2-skeleton-row">
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
              <div className="skeleton-line" />
            </div>
          ))}
        </div>
      ) : banks && banks.length === 0 ? (
        <div className="empty-box">
          <p>No banks registered yet.</p>
        </div>
      ) : banks ? (
        <div className="panel">
          <div className="data-table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">Bank</th>
                  <th scope="col">Status</th>
                  <th scope="col">Officer</th>
                  <th scope="col">Requested</th>
                  <th scope="col" className="col-num">
                    Cases
                  </th>
                  <th scope="col" className="col-num">
                    Actions
                  </th>
                </tr>
              </thead>
              <tbody>
                {banks.map((b) => {
                  const isBusy = busyBank === b.bank;
                  const canApprove = b.status === 'PENDING' || b.status === 'SUSPENDED';
                  const canSuspend = b.status === 'APPROVED';
                  return (
                    <tr key={b.bank}>
                      <td>
                        <div style={{ fontWeight: 600 }}>{b.name}</div>
                        <div className="mono countdown-muted">{b.bank}</div>
                      </td>
                      <td>
                        <span className="tag tag-neutral">{adminBankStatusLabel(b.status)}</span>
                      </td>
                      <td>
                        {b.officer ? (
                          <>
                            <div>{b.officer}</div>
                            {b.email && <div className="countdown-muted">{b.email}</div>}
                          </>
                        ) : (
                          <span className="countdown-muted">—</span>
                        )}
                      </td>
                      <td className="num countdown-muted">
                        {b.requestedAt ? formatCityDateTime(b.requestedAt) : '—'}
                      </td>
                      <td className="col-num num">{b.cases}</td>
                      <td className="col-num">
                        <div className="bank-actions">
                          {canApprove && (
                            <button
                              type="button"
                              className="btn btn-primary btn-small"
                              disabled={isBusy}
                              onClick={() => void handleApprove(b.bank)}
                            >
                              {isBusy ? 'Saving…' : 'Approve'}
                            </button>
                          )}
                          {canSuspend && (
                            <button
                              type="button"
                              className="btn btn-secondary btn-small"
                              disabled={isBusy}
                              onClick={() => setConfirmSuspend(b)}
                            >
                              Suspend
                            </button>
                          )}
                          {!canApprove && !canSuspend && (
                            <span className="countdown-muted">Waiting for request</span>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="data-mobile-list">
            {banks.map((b) => {
              const isBusy = busyBank === b.bank;
              const canApprove = b.status === 'PENDING' || b.status === 'SUSPENDED';
              const canSuspend = b.status === 'APPROVED';
              return (
                <div key={b.bank} className="data-mobile-item">
                  <div className="data-mobile-row">
                    <div>
                      <strong>{b.name}</strong>{' '}
                      <span className="mono countdown-muted">{b.bank}</span>
                    </div>
                    <span className="tag tag-neutral">{adminBankStatusLabel(b.status)}</span>
                  </div>
                  <div className="data-mobile-row countdown-muted">
                    <span>{b.officer ?? 'No officer yet'}</span>
                    <span className="num">{b.cases} cases</span>
                  </div>
                  {b.email && <div className="countdown-muted">{b.email}</div>}
                  <div className="notice-actions" style={{ marginTop: '4px' }}>
                    {canApprove && (
                      <button
                        type="button"
                        className="btn btn-primary btn-small"
                        disabled={isBusy}
                        onClick={() => void handleApprove(b.bank)}
                      >
                        {isBusy ? 'Saving…' : 'Approve'}
                      </button>
                    )}
                    {canSuspend && (
                      <button
                        type="button"
                        className="btn btn-secondary btn-small"
                        disabled={isBusy}
                        onClick={() => setConfirmSuspend(b)}
                      >
                        Suspend
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      ) : null}

      {/* Suspend confirmation dialog */}
      {confirmSuspend && (
        <div
          className="dialog-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="suspend-dialog-title"
          onClick={(e) => {
            if (e.target === e.currentTarget && !busyBank) setConfirmSuspend(null);
          }}
        >
          <div ref={dialogRef} className="dialog-card">
            <h2 id="suspend-dialog-title" className="dialog-title">
              Suspend {confirmSuspend.name}?
            </h2>
            <p className="dialog-body">
              Their portal closes. The AI keeps handling their cases.
            </p>
            <div className="dialog-actions">
              <button
                type="button"
                className="btn btn-secondary"
                disabled={busyBank !== null}
                onClick={() => setConfirmSuspend(null)}
              >
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-danger"
                disabled={busyBank !== null}
                onClick={() => void handleConfirmSuspend()}
              >
                {busyBank ? 'Suspending…' : 'Suspend portal'}
              </button>
            </div>
          </div>
        </div>
      )}
    </Layout>
  );
}
