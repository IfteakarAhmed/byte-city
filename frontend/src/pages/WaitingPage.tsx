import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { IS_MOCK } from '../api/client';
import { mockApproveCurrent } from '../api/mockData';
import { useSession } from '../context/SessionContext';

export function WaitingPage() {
  const { me, refreshMe, refreshRuns, setMe, signOut } = useSession();
  const navigate = useNavigate();
  const [lastChecked, setLastChecked] = useState<string>('');

  useEffect(() => {
    const check = async () => {
      const updated = await refreshMe();
      const now = new Date();
      setLastChecked(
        `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}:${String(now.getSeconds()).padStart(2, '0')}`
      );
      if (updated?.status === 'APPROVED') {
        await refreshRuns();
        navigate('/cases', { replace: true });
      } else if (updated?.status === 'SUSPENDED') {
        navigate('/suspended', { replace: true });
      }
    };

    const timer = window.setInterval(() => {
      void check();
    }, 5000);

    return () => window.clearInterval(timer);
  }, [refreshMe, refreshRuns, navigate]);

  const handleSignOut = async () => {
    await signOut();
    navigate('/signin', { replace: true });
  };

  const handleMockApprove = async () => {
    const approved = mockApproveCurrent();
    if (approved) {
      setMe(approved);
      await refreshRuns();
      navigate('/cases', { replace: true });
    }
  };

  return (
    <div className="auth-page">
      <main className="auth-card">
        <div className="auth-header">
          <span className="auth-brand">Golden Hour</span>
          <h1 className="auth-title">Waiting for approval</h1>
          <p className="auth-desc">
            The City Banking Office administrator reviews and approves bank portal access. This page
            checks automatically every 5 seconds.
          </p>
        </div>

        <div className="auth-status-meta">
          <div>
            Bank: <strong>{me?.bankName ?? me?.bank ?? 'Pending bank'}</strong>
          </div>
          <div>
            Officer: <strong>{me?.name ?? 'Pending account'}</strong>
          </div>
          <div>
            Status: <span className="tag tag-moving">Waiting for approval</span>
          </div>
          {lastChecked && <div className="num">Last checked at {lastChecked}</div>}
        </div>

        <div className="auth-actions">
          <button type="button" className="btn btn-secondary" onClick={handleSignOut}>
            Sign out
          </button>
          {IS_MOCK && (
            <button type="button" className="btn btn-primary" onClick={handleMockApprove}>
              Approve now (mock)
            </button>
          )}
        </div>
      </main>
    </div>
  );
}
