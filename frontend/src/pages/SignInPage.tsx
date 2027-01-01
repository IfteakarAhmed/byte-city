import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, IS_MOCK, login } from '../api/client';
import { useSession } from '../context/SessionContext';

export function SignInPage() {
  const { setMe, refreshRuns } = useSession();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const finishSignIn = async (userEmail: string, userPassword: string) => {
    setError(null);
    setSubmitting(true);
    try {
      const user = await login(userEmail, userPassword);
      setMe(user);
      if (user.status === 'PENDING') {
        navigate('/waiting', { replace: true });
      } else if (user.status === 'SUSPENDED') {
        navigate('/suspended', { replace: true });
      } else {
        await refreshRuns();
        navigate('/cases', { replace: true });
      }
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
      } else {
        setError('Could not sign in. Try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    void finishSignIn(email, password);
  };

  return (
    <div className="auth-page">
      <main className="auth-card">
        <div className="auth-header">
          <span className="auth-brand">Golden Hour</span>
          <h1 className="auth-title">Sign in</h1>
          <p className="auth-desc">Fraud operations portal for Byte City banks.</p>
        </div>

        <form className="auth-form" onSubmit={handleSubmit} noValidate>
          {error && (
            <div className="auth-error" role="alert">
              {error}
            </div>
          )}

          <div className="field">
            <label htmlFor="signin-email" className="field-label">
              Email
            </label>
            <input
              id="signin-email"
              type="email"
              className="input"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@bank.example"
            />
          </div>

          <div className="field">
            <label htmlFor="signin-password" className="field-label">
              Password
            </label>
            <input
              id="signin-password"
              type="password"
              className="input"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </div>

          <button type="submit" className="btn btn-primary" disabled={submitting}>
            {submitting ? 'Signing in…' : 'Sign in'}
          </button>
        </form>

        <div className="auth-footer">
          New bank? <Link to="/signup">Ask to join.</Link>
        </div>

        {IS_MOCK && (
          <div className="mock-accounts">
            <span className="mock-accounts-title">Mock mode quick sign-in</span>
            <div className="mock-accounts-grid">
              <button
                type="button"
                className="btn btn-secondary btn-small"
                onClick={() => void finishSignIn('farhana@neonbank.example', 'mock')}
              >
                Neon Bank
              </button>
              <button
                type="button"
                className="btn btn-secondary btn-small"
                onClick={() => void finishSignIn('admin@citybanking.example', 'mock')}
              >
                City Admin
              </button>
              <button
                type="button"
                className="btn btn-secondary btn-small"
                onClick={() => void finishSignIn('pending@skyline.example', 'mock')}
              >
                Pending bank
              </button>
              <button
                type="button"
                className="btn btn-secondary btn-small"
                onClick={() => void finishSignIn('suspended@oldharbour.example', 'mock')}
              >
                Suspended bank
              </button>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
