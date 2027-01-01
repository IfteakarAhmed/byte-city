import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { ApiError, getMe, getRuns, logout as apiLogout } from '../api/client';
import { Me, Run } from '../types/api';

interface SessionContextValue {
  me: Me | null;
  loading: boolean;
  runs: Run[];
  runsFetchedAt: number;
  runsLoading: boolean;
  runsError: string | null;
  setMe: (me: Me | null) => void;
  refreshMe: () => Promise<Me | null>;
  refreshRuns: () => Promise<Run[]>;
  signOut: () => Promise<void>;
}

const SessionContext = createContext<SessionContextValue | null>(null);

export function SessionProvider({ children }: { children: React.ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [loading, setLoading] = useState(true);
  const [runs, setRuns] = useState<Run[]>([]);
  const [runsFetchedAt, setRunsFetchedAt] = useState<number>(() => Date.now());
  const [runsLoading, setRunsLoading] = useState(false);
  const [runsError, setRunsError] = useState<string | null>(null);

  const refreshMe = useCallback(async (): Promise<Me | null> => {
    try {
      const user = await getMe();
      setMe(user);
      return user;
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
          setMe(null);
          return null;
        }
        if (err.status === 403 && (err.code === 'PENDING' || err.code === 'SUSPENDED')) {
          setMe((prev) =>
            prev
              ? { ...prev, status: err.code as 'PENDING' | 'SUSPENDED' }
              : {
                  role: 'BANK',
                  name: 'Bank Officer',
                  bank: null,
                  bankName: null,
                  status: err.code as 'PENDING' | 'SUSPENDED',
                }
          );
          return null;
        }
      }
      setMe(null);
      return null;
    }
  }, []);

  const refreshRuns = useCallback(async (): Promise<Run[]> => {
    setRunsLoading(true);
    setRunsError(null);
    try {
      const list = await getRuns();
      setRuns(list);
      setRunsFetchedAt(Date.now());
      return list;
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not load runs.';
      setRunsError(msg);
      return [];
    } finally {
      setRunsLoading(false);
    }
  }, []);

  useEffect(() => {
    let active = true;
    (async () => {
      const user = await refreshMe();
      if (!active) return;
      setLoading(false);
      if (user && user.status === 'APPROVED') {
        await refreshRuns();
      }
    })();
    return () => {
      active = false;
    };
  }, [refreshMe, refreshRuns]);

  useEffect(() => {
    if (me?.status === 'APPROVED' && runs.length === 0 && !runsLoading) {
      void refreshRuns();
    }
  }, [me?.status, runs.length, runsLoading, refreshRuns]);

  // Keep city time & active run status fresh while a run is active
  const hasActiveRun = runs.some((r) => r.status === 'RUNNING' || r.status === 'JOINING');
  useEffect(() => {
    if (me?.status !== 'APPROVED' || !hasActiveRun) return;
    const id = window.setInterval(() => {
      void getRuns()
        .then((list) => {
          setRuns(list);
          setRunsFetchedAt(Date.now());
        })
        .catch(() => {});
    }, 3000);
    return () => window.clearInterval(id);
  }, [me?.status, hasActiveRun]);

  const signOut = useCallback(async () => {
    try {
      await apiLogout();
    } finally {
      setMe(null);
      setRuns([]);
    }
  }, []);

  return (
    <SessionContext.Provider
      value={{
        me,
        loading,
        runs,
        runsFetchedAt,
        runsLoading,
        runsError,
        setMe,
        refreshMe,
        refreshRuns,
        signOut,
      }}
    >
      {children}
    </SessionContext.Provider>
  );
}

export function useSession(): SessionContextValue {
  const ctx = useContext(SessionContext);
  if (!ctx) throw new Error('useSession must be used inside SessionProvider');
  return ctx;
}
