import { useNavigate } from 'react-router-dom';
import { useSession } from '../context/SessionContext';

export function SuspendedPage() {
  const { me, signOut } = useSession();
  const navigate = useNavigate();

  const handleSignOut = async () => {
    await signOut();
    navigate('/signin', { replace: true });
  };

  return (
    <div className="auth-page">
      <main className="auth-card">
        <div className="auth-header">
          <span className="auth-brand">Golden Hour</span>
          <h1 className="auth-title">Portal access suspended</h1>
          <p className="auth-desc">
            {me?.bankName ? `${me.bankName}’s` : 'Your bank’s'} portal has been closed by the City
            Banking Office. The automated system continues handling your cases.
          </p>
        </div>

        <div className="auth-status-meta">
          <div>
            Status: <span className="tag tag-lost">Suspended</span>
          </div>
          <div>Contact the City Banking Office administrator to restore portal access.</div>
        </div>

        <div className="auth-actions">
          <button type="button" className="btn btn-secondary" onClick={handleSignOut}>
            Sign out
          </button>
        </div>
      </main>
    </div>
  );
}
