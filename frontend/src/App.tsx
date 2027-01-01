import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { SessionProvider, useSession } from './context/SessionContext';
import { AdminActivityPage } from './pages/AdminActivityPage';
import { AdminBanksPage } from './pages/AdminBanksPage';
import { AdminCostPage } from './pages/AdminCostPage';
import { AdminFailuresPage } from './pages/AdminFailuresPage';
import { CaseDetailPage } from './pages/CaseDetailPage';
import { CasesPage } from './pages/CasesPage';
import { DocumentsPage } from './pages/DocumentsPage';
import { FreezesPage } from './pages/FreezesPage';
import { NoticesPage } from './pages/NoticesPage';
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

function RequireAdmin({ children }: { children: React.ReactNode }) {
  const { me, loading } = useSession();
  if (loading) return <LoadingScreen />;
  if (!me) return <Navigate to="/signin" replace />;
  if (me.status === 'PENDING') return <Navigate to="/waiting" replace />;
  if (me.status === 'SUSPENDED') return <Navigate to="/suspended" replace />;
  if (me.role !== 'ADMIN') return <Navigate to="/cases" replace />;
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

function StatusRoute({
  expected,
  element,
}: {
  expected: 'PENDING' | 'SUSPENDED';
  element: React.ReactNode;
}) {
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
                <FreezesPage />
              </RequireApproved>
            }
          />
          <Route
            path="/notices"
            element={
              <RequireApproved>
                <NoticesPage />
              </RequireApproved>
            }
          />
          <Route
            path="/documents"
            element={
              <RequireApproved>
                <DocumentsPage />
              </RequireApproved>
            }
          />
          <Route
            path="/documents/:id"
            element={
              <RequireApproved>
                <DocumentsPage />
              </RequireApproved>
            }
          />

          <Route
            path="/admin/banks"
            element={
              <RequireAdmin>
                <AdminBanksPage />
              </RequireAdmin>
            }
          />
          <Route
            path="/admin/activity"
            element={
              <RequireAdmin>
                <AdminActivityPage />
              </RequireAdmin>
            }
          />
          <Route
            path="/admin/failures"
            element={
              <RequireAdmin>
                <AdminFailuresPage />
              </RequireAdmin>
            }
          />
          <Route
            path="/admin/cost"
            element={
              <RequireAdmin>
                <AdminCostPage />
              </RequireAdmin>
            }
          />

          <Route path="*" element={<Navigate to="/cases" replace />} />
        </Routes>
      </BrowserRouter>
    </SessionProvider>
  );
}

export default App;
