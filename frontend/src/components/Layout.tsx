import React, { useCallback, useEffect, useRef, useState } from 'react';
import { NavLink, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { useSession } from '../context/SessionContext';
import { Run } from '../types/api';
import { formatCityTime } from '../utils/format';
import { useFocusTrap } from '../utils/useFocusTrap';
import { RunStatusTag } from './StateBadge';

interface LayoutProps {
  title: string;
  children: React.ReactNode;
}

export function useSelectedRun(): {
  runs: Run[];
  selectedRun: Run | null;
  runKey: string | undefined;
  setRunKey: (nextRunKey: string) => void;
} {
  const { runs } = useSession();
  const [searchParams, setSearchParams] = useSearchParams();
  const paramRun = searchParams.get('run') ?? undefined;

  const selectedRun =
    (paramRun ? runs.find((r) => r.runKey === paramRun) : undefined) ?? runs[0] ?? null;

  const setRunKey = (nextRunKey: string) => {
    const next = new URLSearchParams(searchParams);
    next.set('run', nextRunKey);
    setSearchParams(next, { replace: false });
  };

  return {
    runs,
    selectedRun,
    runKey: selectedRun?.runKey ?? paramRun,
    setRunKey,
  };
}

export function Layout({ title, children }: LayoutProps) {
  const { me, signOut } = useSession();
  const { runs, selectedRun, setRunKey } = useSelectedRun();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const sidebarRef = useRef<HTMLElement | null>(null);
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();

  useEffect(() => {
    setDrawerOpen(false);
  }, [location.pathname]);

  const closeDrawer = useCallback(() => setDrawerOpen(false), []);
  useFocusTrap(drawerOpen, sidebarRef, closeDrawer);

  const runSuffix = searchParams.get('run')
    ? `?run=${encodeURIComponent(searchParams.get('run')!)}`
    : '';

  const navItems =
    me?.role === 'ADMIN'
      ? [
          { to: `/cases${runSuffix}`, matchPath: '/cases', label: 'Cases' },
          { to: `/admin/banks`, matchPath: '/admin/banks', label: 'Banks' },
          { to: `/admin/activity${runSuffix}`, matchPath: '/admin/activity', label: 'Activity' },
          { to: `/admin/failures${runSuffix}`, matchPath: '/admin/failures', label: 'Failures' },
          { to: `/admin/cost${runSuffix}`, matchPath: '/admin/cost', label: 'Cost' },
        ]
      : [
          { to: `/cases${runSuffix}`, matchPath: '/cases', label: 'Cases' },
          { to: `/freezes${runSuffix}`, matchPath: '/freezes', label: 'Freezes' },
          { to: `/notices`, matchPath: '/notices', label: 'Notices' },
          { to: `/documents`, matchPath: '/documents', label: 'Documents' },
        ];

  const handleSignOut = async () => {
    await signOut();
    navigate('/signin', { replace: true });
  };

  return (
    <div className="app-shell">
      <a href="#main-content" className="skip-link">
        Skip to content
      </a>

      <div
        className={`drawer-backdrop${drawerOpen ? ' open' : ''}`}
        onClick={() => setDrawerOpen(false)}
        aria-hidden="true"
      />

      <aside
        ref={sidebarRef}
        className={`sidebar nav-drawer${drawerOpen ? ' open' : ''}`}
        aria-label="Primary navigation"
      >
        <div className="sidebar-brand">
          <div>
            <span className="sidebar-brand-name">Golden Hour</span>
            <span className="sidebar-brand-sub">
              {me?.role === 'ADMIN' ? 'City Banking Office' : me?.bankName ?? 'Bank Portal'}
            </span>
          </div>
          <button
            type="button"
            className="sidebar-close"
            onClick={() => setDrawerOpen(false)}
            aria-label="Close navigation menu"
          >
            Close
          </button>
        </div>

        <nav className="sidebar-nav">
          {navItems.map((item) => {
            const isActive =
              item.matchPath === '/cases'
                ? location.pathname === '/cases' || location.pathname.startsWith('/cases/')
                : item.matchPath === '/documents'
                  ? location.pathname === '/documents' ||
                    location.pathname.startsWith('/documents/')
                  : location.pathname === item.matchPath;
            return (
              <NavLink
                key={item.matchPath}
                to={item.to}
                className={`sidebar-link${isActive ? ' active' : ''}`}
              >
                <span>{item.label}</span>
              </NavLink>
            );
          })}
        </nav>

        {me && (
          <div className="sidebar-user">
            <div className="sidebar-user-name">{me.name}</div>
            <div className="sidebar-user-bank">
              {me.role === 'ADMIN' ? 'Administrator' : me.bankName ?? me.bank}
            </div>
            <button type="button" className="sidebar-signout" onClick={handleSignOut}>
              Sign out
            </button>
          </div>
        )}
      </aside>

      <div className="workspace">
        <header className="topbar">
          <div className="topbar-inner">
            <div className="topbar-left">
              <button
                type="button"
                className="menu-btn"
                onClick={() => setDrawerOpen(true)}
                aria-expanded={drawerOpen}
                aria-label="Open navigation menu"
              >
                Menu
              </button>
              <h1 className="page-title">{title}</h1>
            </div>

            {runs.length > 0 && selectedRun && (
              <div className="run-bar">
                <div className="run-select-wrap">
                  <label htmlFor="run-selector" className="run-select-label">
                    Run
                  </label>
                  <select
                    id="run-selector"
                    className="run-select"
                    value={selectedRun.runKey}
                    onChange={(e) => setRunKey(e.target.value)}
                  >
                    {runs.map((r) => (
                      <option key={r.runKey} value={r.runKey}>
                        {r.runId} ({r.caseCount} {r.caseCount === 1 ? 'case' : 'cases'})
                      </option>
                    ))}
                  </select>
                </div>
                <RunStatusTag status={selectedRun.status} />
                <span className="city-clock num">
                  City time <strong>{formatCityTime(selectedRun.cityNow)}</strong>
                </span>
              </div>
            )}
          </div>
        </header>

        <main id="main-content" tabIndex={-1} className="main-content">
          {children}
        </main>
      </div>
    </div>
  );
}
