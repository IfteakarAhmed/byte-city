import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useSession } from '../context/SessionContext';
import { CaseDetail, Run } from '../types/api';
import {
  bankName,
  computeCityCountdown,
  formatCityTime,
  formatTk,
  formatUsd,
  relationLabel,
} from '../utils/format';
import { FileResultTag, FreezeStatusTag } from './StateBadge';

interface CaseSidebarProps {
  detail: CaseDetail;
  selectedRun: Run | null;
  runKey: string | undefined;
}

export function CaseSidebar({ detail, selectedRun, runKey }: CaseSidebarProps) {
  const { runsFetchedAt } = useSession();
  const [nowMs, setNowMs] = useState(() => Date.now());
  const linkSuffix = runKey ? `?run=${encodeURIComponent(runKey)}` : '';

  const hasLiveTempFreeze =
    selectedRun?.status === 'RUNNING' &&
    detail.freezes.some((fz) => fz.kind === 'TEMPORARY' && fz.status === 'ACTIVE');

  useEffect(() => {
    if (!hasLiveTempFreeze) return;
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [hasLiveTempFreeze]);

  const hasUnsure = detail.unsure.length > 0;
  const hasActiveFreeze = detail.freezes.some(
    (fz) => fz.status !== 'RELEASED' && fz.status !== 'LAPSED'
  );

  const unsurePanel = (
    <section className="panel side-panel">
      <h2 className="section-heading">What we were unsure about</h2>
      {hasUnsure ? (
        <ul className="side-unsure-list">
          {detail.unsure.map((item, idx) => (
            <li key={idx}>{item}</li>
          ))}
        </ul>
      ) : (
        <p className="side-muted">No open uncertainties recorded for this case.</p>
      )}
    </section>
  );

  const freezesPanel = (
    <section className="panel side-panel">
      <h2 className="section-heading">Freezes</h2>
      {detail.freezes.length === 0 ? (
        <p className="side-muted">No freezes placed on this case.</p>
      ) : (
        <ul className="side-list">
          {detail.freezes.map((fz) => {
            const cd =
              fz.kind === 'TEMPORARY' && fz.status === 'ACTIVE'
                ? computeCityCountdown(fz.endsAt, selectedRun, runsFetchedAt, nowMs)
                : null;
            return (
              <li key={fz.id} className="freeze-item">
                <div className="freeze-top">
                  <span className="freeze-amount num">{formatTk(fz.amount)}</span>
                  <FreezeStatusTag status={fz.status} />
                </div>
                <div className="freeze-meta">
                  <span>
                    {bankName(fz.bank)} · <span className="mono">{fz.account}</span>
                  </span>
                  <span>{fz.kind === 'PERMANENT' ? 'Permanent' : 'Temporary'}</span>
                </div>
                {fz.kind === 'TEMPORARY' && fz.endsAt && (
                  <div className="freeze-countdown num">
                    {cd
                      ? `${cd.label} · Ends ${formatCityTime(fz.endsAt)} unless confirmed`
                      : `Ends ${formatCityTime(fz.endsAt)} unless confirmed`}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );

  return (
    <>
      {(hasUnsure || hasActiveFreeze) && (
        <aside className="case-side-priority" aria-label="Priority case details">
          {hasUnsure && unsurePanel}
          {hasActiveFreeze && freezesPanel}
        </aside>
      )}

      <aside className="case-side-secondary" aria-label="Case details">
        {!hasUnsure && unsurePanel}
        {!hasActiveFreeze && freezesPanel}

      {/* 3. Linked cases */}
      <section className="panel side-panel">
        <h2 className="section-heading">Linked cases</h2>
        {detail.linkedCases.length === 0 ? (
          <p className="side-muted">No linked cases in this run.</p>
        ) : (
          <ul className="side-list">
            {detail.linkedCases.map((lc) => (
              <li key={lc.id} className="linked-case-item">
                <Link to={`/cases/${encodeURIComponent(lc.id)}${linkSuffix}`} className="mono">
                  {lc.id}
                </Link>
                <span className="linked-case-reason">{lc.reason}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      {/* 4. Caller's message */}
      <section className="panel side-panel">
        <h2 className="section-heading">Caller’s message</h2>
        {detail.caller ? (
          <>
            <div className="caller-header">
              <span className="caller-name">{detail.caller.name}</span>
              <span className="tag tag-neutral">{relationLabel(detail.caller.relation)}</span>
            </div>
            <div className="message-quote">{detail.caller.message}</div>
            {detail.caller.files.length > 0 && (
              <div className="caller-files">
                {detail.caller.files.map((file) => (
                  <div key={file.id} className="caller-file-item">
                    <div className="caller-file-top">
                      <span className="mono">{file.name}</span>
                      <FileResultTag result={file.result} />
                    </div>
                    {file.notes.length > 0 && (
                      <ul className="caller-file-notes">
                        {file.notes.map((n, i) => (
                          <li key={i}>{n}</li>
                        ))}
                      </ul>
                    )}
                  </div>
                ))}
              </div>
            )}
          </>
        ) : (
          <p className="side-muted">
            Caller details belong to another bank and are hidden from this bank’s view.
          </p>
        )}
      </section>

      {/* 5. Reply sent */}
      <section className="panel side-panel">
        <h2 className="section-heading">Reply sent</h2>
        {detail.replies.length === 0 ? (
          <p className="side-muted">
            {detail.caller === null
              ? 'Replies are visible only to the bank the caller wrote to.'
              : 'No reply sent yet.'}
          </p>
        ) : (
          <ul className="side-list">
            {detail.replies.map((rep, idx) => (
              <li key={idx} className="reply-item">
                <span className="reply-time num">{formatCityTime(rep.at)} city time</span>
                <div className="message-quote">{rep.text}</div>
              </li>
            ))}
          </ul>
        )}
      </section>

      {/* Bank report if present */}
      {detail.reportToBank && (
        <section className="panel side-panel">
          <h2 className="section-heading">Report to bank</h2>
          <p style={{ fontSize: 'var(--text-body)', color: 'var(--ink)' }}>
            {detail.reportToBank}
          </p>
        </section>
      )}

      {/* 6. LLM cost */}
      <section className="panel side-panel">
        <h2 className="section-heading">LLM cost</h2>
        <div className="llm-row num">
          <strong>{formatUsd(detail.llm.cost)}</strong>
          <span className="side-muted">
            {detail.llm.calls} {detail.llm.calls === 1 ? 'call' : 'calls'}
          </span>
        </div>
      </section>
      </aside>
    </>
  );
}
