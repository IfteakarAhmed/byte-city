import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { ApiError, getCaseDetail, submitCorrection } from '../api/client';
import { CaseSidebar } from '../components/CaseSidebar';
import { Layout, useSelectedRun } from '../components/Layout';
import { MoneyMap } from '../components/MoneyMap';
import { CaseOutcomeTag, CaseStatusTag } from '../components/StateBadge';
import { Timeline } from '../components/Timeline';
import { CaseDetail } from '../types/api';
import { formatCityTime } from '../utils/format';

export function CaseDetailPage() {
  const { id } = useParams<{ id: string }>();
  const { selectedRun, runKey } = useSelectedRun();
  const [searchParams] = useSearchParams();
  const navigate = useNavigate();

  const [detail, setDetail] = useState<CaseDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<{ status?: number; message: string } | null>(null);

  const [hoveredNodeId, setHoveredNodeId] = useState<string | null>(null);
  const [pinnedNodeId, setPinnedNodeId] = useState<string | null>(null);

  const fetchDetail = useCallback(
    async (isBackground: boolean) => {
      if (!id) return;
      if (!isBackground) setLoading(true);
      setError(null);
      try {
        const res = await getCaseDetail(id, runKey);
        setDetail(res);
      } catch (err) {
        if (err instanceof ApiError) {
          if (err.status === 401 || err.code === 'NOT_SIGNED_IN') {
            navigate('/signin', { replace: true });
            return;
          }
          if (err.status === 403 && err.code === 'PENDING') {
            navigate('/waiting', { replace: true });
            return;
          }
          if (err.status === 403 && err.code === 'SUSPENDED') {
            navigate('/suspended', { replace: true });
            return;
          }
          if (err.status === 403 || err.status === 404) {
            setError({
              status: err.status,
              message: 'This case was not found or does not belong to your bank.',
            });
          } else {
            setError({ status: err.status, message: err.message });
          }
        } else {
          setError({ message: 'Could not load this case.' });
        }
      } finally {
        if (!isBackground) setLoading(false);
      }
    },
    [id, runKey, navigate]
  );

  useEffect(() => {
    setHoveredNodeId(null);
    setPinnedNodeId(null);
    void fetchDetail(false);
  }, [fetchDetail]);

  const isRunActive = selectedRun?.status === 'RUNNING';
  useEffect(() => {
    if (!isRunActive) return;
    const timer = window.setInterval(() => {
      void fetchDetail(true);
    }, 3000);
    return () => window.clearInterval(timer);
  }, [isRunActive, fetchDetail]);

  const effectiveNodeId = pinnedNodeId ?? hoveredNodeId;

  useEffect(() => {
    if (!effectiveNodeId) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      setPinnedNodeId(null);
      setHoveredNodeId(null);
      const active = document.activeElement as HTMLElement | SVGElement | null;
      if (active && active.classList.contains('map-node-group') && 'blur' in active) {
        active.blur();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [effectiveNodeId]);

  const hasStepLinks = useMemo(
    () => Boolean(detail?.steps.some((s) => s.nodeIds && s.nodeIds.length > 0)),
    [detail]
  );

  // Link map nodes to timeline steps only via optional steps[].nodeIds (pending backend approval)
  const highlightedStepIds = useMemo(() => {
    const matched = new Set<number>();
    if (!detail || !effectiveNodeId) return matched;
    for (const step of detail.steps) {
      if (step.nodeIds?.includes(effectiveNodeId)) {
        matched.add(step.id);
      }
    }
    return matched;
  }, [detail, effectiveNodeId]);

  const pinnedStepIds = useMemo(() => {
    const matched = new Set<number>();
    if (!detail || !pinnedNodeId) return matched;
    for (const step of detail.steps) {
      if (step.nodeIds?.includes(pinnedNodeId)) {
        matched.add(step.id);
      }
    }
    return matched;
  }, [detail, pinnedNodeId]);

  const handleCorrection = async (stepId: number, note: string) => {
    if (!detail) return;
    const saved = await submitCorrection(detail.id, stepId, note, runKey);
    setDetail((prev) => (prev ? { ...prev, correction: saved } : prev));
  };

  const backParams = new URLSearchParams();
  if (runKey) backParams.set('run', runKey);
  const viewParam = searchParams.get('view');
  if (viewParam) backParams.set('view', viewParam);
  const backUrl = `/cases${backParams.toString() ? `?${backParams.toString()}` : ''}`;

  return (
    <Layout title={detail ? `Case ${detail.id}` : id ? `Case ${id}` : 'Case'}>
      <div className="case-crumb">
        <Link to={backUrl} className="case-back-link">
          ← Back to cases
        </Link>
        {detail && (
          <div className="case-id-meta num">
            <span className="mono">{detail.id}</span>
            <span>Opened {formatCityTime(detail.openedAt)} city time</span>
            {detail.closedAt && <span>· Closed {formatCityTime(detail.closedAt)}</span>}
          </div>
        )}
      </div>

      {error && (
        <div className="error-box" role="alert">
          <span>{error.message}</span>
          {error.status !== 403 && error.status !== 404 ? (
            <button
              type="button"
              className="btn btn-secondary btn-small"
              onClick={() => void fetchDetail(false)}
            >
              Retry
            </button>
          ) : (
            <Link to={backUrl} className="btn btn-secondary btn-small">
              Return to cases
            </Link>
          )}
        </div>
      )}

      {loading && !detail ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 'var(--space-6)' }}>
          <div className="panel" style={{ padding: 'var(--space-6)' }}>
            <div className="skeleton-line lg" style={{ width: '82%', marginBottom: '12px' }} />
            <div className="skeleton-line" style={{ width: '48%' }} />
          </div>
          <div className="panel" style={{ padding: 'var(--space-6)' }}>
            <div className="skeleton-line" style={{ width: '160px', marginBottom: '16px' }} />
            <div className="skeleton-line" style={{ height: '140px', width: '100%' }} />
          </div>
        </div>
      ) : detail ? (
        <>
          {/* 1. The sentence, 20px — most important thing on the page */}
          <section className="panel case-hero" aria-label="Case summary">
            <p className="case-sentence">{detail.sentence}</p>
            <div className="case-hero-tags">
              {detail.urgent && <span className="tag tag-moving">Urgent</span>}
              {detail.unsure.length > 0 && <span className="tag tag-neutral">Unsure</span>}
              <CaseStatusTag status={detail.status} />
              {detail.outcome && <CaseOutcomeTag outcome={detail.outcome} />}
            </div>
          </section>

          {/* 2. Money map (SVG on desktop/tablet, indented list on phone) */}
          <MoneyMap
            map={detail.map}
            activeNodeId={hoveredNodeId}
            pinnedNodeId={pinnedNodeId}
            hasStepLinks={hasStepLinks}
            onHoverNode={setHoveredNodeId}
            onTogglePin={(nodeId) =>
              setPinnedNodeId((prev) => (prev === nodeId ? null : nodeId))
            }
            onClearPin={() => setPinnedNodeId(null)}
          />

          {/* 3. Timeline (left) + narrow column (right) */}
          <div className="case-grid">
            <Timeline
              steps={detail.steps}
              highlightedStepIds={highlightedStepIds}
              pinnedStepIds={pinnedStepIds}
              correction={detail.correction}
              onSubmitCorrection={handleCorrection}
            />
            <CaseSidebar
              detail={detail}
              selectedRun={selectedRun}
              runKey={runKey}
            />
          </div>
        </>
      ) : null}
    </Layout>
  );
}
