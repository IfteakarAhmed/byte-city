import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { SessionProvider, useSession } from './context/SessionContext';
import { CaseDetailPage } from './pages/CaseDetailPage';
import { CasesPage } from './pages/CasesPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { SignInPage } from './pages/SignInPage';
import { SignUpPage } from './pages/SignUpPage';
import { SuspendedPage } from './pages/SuspendedPage';
import { WaitingPage } from './pages/WaitingPage';

function LoadingScreen() {
  return (
    <div className="auth-page">
      <div className="auth-card" aria-label="Loading portal">
        <div className="skeleton-line lg" style={{ width: '55%' }} />
        <div className="skeleton-line" style={{ width: '90%' }} />
        <div className="skeleton-line" style={{ width: '75%' }} />
      </div>
    </div>
  );
}

function RequireApproved({ children }: { children: React.ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <LoadingScreen />;
  if (!me) return <Navigate to="/signin" replace />;
  if (me.status === 'PENDING') return <Navigate to="/waiting" replace />;
  if (me.status === 'SUSPENDED') return <Navigate to="/suspended" replace />;
  return <>{children}</>;
}

function PublicOnly({ children }: { children: React.ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <LoadingScreen />;
  if (me) {
    if (me.status === 'PENDING') return <Navigate to="/waiting" replace />;
    if (me.status === 'SUSPENDED') return <Navigate to="/suspended" replace />;
    return <Navigate to="/cases" replace />;
  }
  return <>{children}</>;
}

function StatusRoute({ expected, element }: { expected: 'PENDING' | 'SUSPENDED'; element: React.ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <LoadingScreen />;
  if (!me) return <Navigate to="/signin" replace />;
  if (me.status === 'APPROVED') return <Navigate to="/cases" replace />;
  if (me.status !== expected) {
    return <Navigate to={me.status === 'PENDING' ? '/waiting' : '/suspended'} replace />;
  }
  return <>{element}</>;
}

export function App() {
  return (
    <SessionProvider>
      <BrowserRouter>
        <Routes>
          <Route
            path="/signin"
            element={
              <PublicOnly>
                <SignInPage />
              </PublicOnly>
            }
          />
          <Route
            path="/signup"
            element={
              <PublicOnly>
                <SignUpPage />
              </PublicOnly>
            }
          />
          <Route
            path="/waiting"
            element={<StatusRoute expected="PENDING" element={<WaitingPage />} />}
          />
          <Route
            path="/suspended"
            element={<StatusRoute expected="SUSPENDED" element={<SuspendedPage />} />}
          />

          <Route
            path="/cases"
            element={
              <RequireApproved>
                <CasesPage />
              </RequireApproved>
            }
          />
          <Route
            path="/cases/:id"
            element={
              <RequireApproved>
                <CaseDetailPage />
              </RequireApproved>
            }
          />

          <Route
            path="/freezes"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Freezes"
                  description="Active and past freezes placed for your bank will appear here with temporary countdowns."
                />
              </RequireApproved>
            }
          />
          <Route
            path="/notices"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Notices"
                  description="Bank notices for customer replies will appear here. A notice can never allow a freeze."
                />
              </RequireApproved>
            }
          />
          <Route
            path="/documents"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Documents"
                  description="Read-only bank manuals, circulars, and City Banking Office notices will appear here."
                />
              </RequireApproved>
            }
          />

          <Route
            path="/admin/banks"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Banks"
                  description="Approve new bank requests or suspend portal access from this screen."
                />
              </RequireApproved>
            }
          />
          <Route
            path="/admin/activity"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Activity"
                  description="Live cross-bank activity for the selected run will appear here."
                />
              </RequireApproved>
            }
          />
          <Route
            path="/admin/failures"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Failures"
                  description="Ignored duplicates, recovered events, retries, and resolved timeouts will appear here."
                />
              </RequireApproved>
            }
          />
          <Route
            path="/admin/cost"
            element={
              <RequireApproved>
                <PlaceholderPage
                  title="Cost"
                  description="Measured LLM cost in total, per case, and by purpose will appear here."
                />
              </RequireApproved>
            }
          />

          <Route path="*" element={<Navigate to="/cases" replace />} />
        </Routes>
      </BrowserRouter>
    </SessionProvider>
  );
}

export default App;
