import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, signup } from '../api/client';
import { useSession } from '../context/SessionContext';
import { BANK_OPTIONS, BankCode } from '../types/api';

export function SignUpPage() {
  const { setMe } = useSession();
  const navigate = useNavigate();

  const [bank, setBank] = useState<BankCode>('NEON');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!name.trim() || !email.trim() || !password) {
      setError('Fill in your name, email, and password.');
      return;
    }
    setSubmitting(true);
    try {
      const user = await signup({ bank, name: name.trim(), email: email.trim(), password });
      setMe(user);
      navigate('/waiting', { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
      } else {
        setError('Could not submit request. Try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="auth-page">
      <main className="auth-card">
        <div className="auth-header">
          <span className="auth-brand">Golden Hour</span>
          <h1 className="auth-title">Ask to join</h1>
          <p className="auth-desc">
            Request portal access for your bank. The City Banking Office approves new accounts.
          </p>
        </div>

        <form className="auth-form" onSubmit={handleSubmit} noValidate>
          {error && (
            <div className="auth-error" role="alert">
              {error}
            </div>
          )}

          <div className="field">
            <label htmlFor="signup-bank" className="field-label">
              Bank
            </label>
            <select
              id="signup-bank"
              className="select"
              value={bank}
              onChange={(e) => setBank(e.target.value as BankCode)}
            >
              {BANK_OPTIONS.map((b) => (
                <option key={b.code} value={b.code}>
                  {b.name} ({b.code})
                </option>
              ))}
            </select>
          </div>

          <div className="field">
            <label htmlFor="signup-name" className="field-label">
              Your name
            </label>
            <input
              id="signup-name"
              type="text"
              className="input"
              autoComplete="name"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Officer full name"
            />
          </div>

          <div className="field">
            <label htmlFor="signup-email" className="field-label">
              Work email
            </label>
            <input
              id="signup-email"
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
            <label htmlFor="signup-password" className="field-label">
              Password
            </label>
            <input
              id="signup-password"
              type="password"
              className="input"
              autoComplete="new-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </div>

          <button type="submit" className="btn btn-primary" disabled={submitting}>
            {submitting ? 'Sending request…' : 'Send request'}
          </button>
        </form>

        <div className="auth-footer">
          Already approved? <Link to="/signin">Sign in.</Link>
        </div>
      </main>
    </div>
  );
}
