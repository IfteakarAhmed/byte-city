import React, { useEffect, useState } from 'react';
import { CaseCorrection, CaseStep, DecisionLevel } from '../types/api';
import { evidenceKindLabel, formatCityTime, stepKindLabel } from '../utils/format';
import { DecisionLevelTag } from './StateBadge';

function decisionScoreGuide(level: DecisionLevel): string {
  switch (level) {
    case 'HIGH':
      return 'High: 4 or more, freeze now';
    case 'MEDIUM':
      return 'Medium: 2 or 3, watch and ask';
    case 'LOW':
      return 'Low: 1 or less, no freeze';
  }
}

interface TimelineProps {
  steps: CaseStep[];
  highlightedStepIds: Set<number>;
  pinnedStepIds: Set<number>;
  correction: CaseCorrection | null;
  onSubmitCorrection: (stepId: number, note: string) => Promise<void>;
}

export function Timeline({
  steps,
  highlightedStepIds,
  pinnedStepIds,
  correction,
  onSubmitCorrection,
}: TimelineProps) {
  // Open the first decision by default so the reasoning is immediately visible
  const [openDecisions, setOpenDecisions] = useState<Set<number>>(() => {
    const first = steps.find((s) => s.decision !== null);
    return first ? new Set([first.id]) : new Set();
  });

  const [editingStepId, setEditingStepId] = useState<number | null>(null);
  const [noteText, setNoteText] = useState('');
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);

  useEffect(() => {
    setOpenDecisions((prev) => {
      if (prev.size > 0) return prev;
      const first = steps.find((s) => s.decision !== null);
      return first ? new Set([first.id]) : prev;
    });
  }, [steps]);

  // Open matching decision(s) only when a map node is explicitly pinned (click or Enter), never on hover/focus
  useEffect(() => {
    if (pinnedStepIds.size === 0) return;
    setOpenDecisions((prev) => {
      let changed = false;
      const next = new Set(prev);
      for (const step of steps) {
        if (step.decision !== null && pinnedStepIds.has(step.id) && !next.has(step.id)) {
          next.add(step.id);
          changed = true;
        }
      }
      return changed ? next : prev;
    });
  }, [pinnedStepIds, steps]);

  const toggleDecision = (id: number) => {
    setOpenDecisions((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const handleSave = async (e: React.FormEvent, stepId: number) => {
    e.preventDefault();
    if (!noteText.trim()) {
      setSaveError('Write a short note explaining what should have happened.');
      return;
    }
    setSaving(true);
    setSaveError(null);
    try {
      await onSubmitCorrection(stepId, noteText.trim());
      setEditingStepId(null);
      setNoteText('');
    } catch (err) {
      setSaveError(err instanceof Error ? err.message : 'Could not save correction.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <section className="panel timeline-panel" aria-label="Case timeline">
      <div className="timeline-header">
        <h2 className="section-heading">Timeline</h2>
        <span className="timeline-hint">
          {highlightedStepIds.size > 0
            ? `Showing ${highlightedStepIds.size} ${highlightedStepIds.size === 1 ? 'step' : 'steps'} for selected account`
            : 'Open any decision to inspect its signals, rule quote, and evidence.'}
        </span>
      </div>

      {steps.length === 0 ? (
        <p className="side-muted">No steps recorded yet.</p>
      ) : (
        <ol className="timeline-list">
          {steps.map((step) => {
            const isHighlighted = highlightedStepIds.has(step.id);
            const hasDecision = step.decision !== null;
            const isOpen = hasDecision && openDecisions.has(step.id);
            const savedForStep = correction && correction.stepId === step.id ? correction : null;

            return (
              <li
                key={step.id}
                className={`timeline-item${isHighlighted ? ' highlighted' : ''}`}
              >
                <div className="timeline-time-col">
                  <span className="timeline-time num">{formatCityTime(step.at)}</span>
                  <span className="timeline-kind">{stepKindLabel(step.kind)}</span>
                </div>

                <div className="timeline-body">
                  <div className="timeline-top-row">
                    <span className="timeline-title">{step.title}</span>
                    {step.decision && (
                      <div className="timeline-score-wrap">
                        <DecisionLevelTag
                          level={step.decision.level}
                          score={step.decision.score}
                        />
                        <span className="timeline-score-guide">
                          {decisionScoreGuide(step.decision.level)}
                        </span>
                      </div>
                    )}
                  </div>

                  <div
                    className={`timeline-result${
                      step.state === 'WAITING'
                        ? ' waiting'
                        : step.state === 'FAILED'
                          ? ' failed'
                          : ''
                    }`}
                  >
                    {step.result}
                  </div>

                  {step.decision && (
                    <p className="timeline-decision-reason">{step.decision.reason}</p>
                  )}

                  {hasDecision && (
                    <div className="timeline-decision-controls">
                      <button
                        type="button"
                        className="decision-toggle"
                        aria-expanded={isOpen}
                        onClick={() => toggleDecision(step.id)}
                      >
                        {isOpen ? 'Hide reasoning' : 'Show reasoning'}
                      </button>
                      {savedForStep && (
                        <span className="tag tag-action">Correction recorded</span>
                      )}
                    </div>
                  )}

                  {isOpen && step.decision && (
                    <div className="decision-card">
                      {/* Signals with points */}
                      {step.decision.signals.length > 0 && (
                        <div>
                          <div className="decision-subhead">Signals and points</div>
                          <ul className="signals-list">
                            {step.decision.signals.map((sig, idx) => (
                              <li key={idx} className="signal-row">
                                <span>{sig.text}</span>
                                <span
                                  className={`signal-points num ${
                                    sig.points < 0 ? 'neg' : 'pos'
                                  }`}
                                >
                                  {sig.points > 0 ? `+${sig.points}` : sig.points}
                                </span>
                              </li>
                            ))}
                            <li className="signal-row signal-total-row">
                              <span>Total score</span>
                              <span className="signal-points num">
                                {step.decision.score > 0
                                  ? `+${step.decision.score}`
                                  : step.decision.score}
                              </span>
                            </li>
                          </ul>
                        </div>
                      )}

                      {/* Rule with quote */}
                      {step.decision.rule && (
                        <div>
                          <div className="decision-subhead">Rule applied</div>
                          <div className="rule-box">
                            <div className="rule-meta">
                              <span className="mono">{step.decision.rule.documentId}</span>
                              <span className="rule-title">{step.decision.rule.title}</span>
                            </div>
                            <blockquote className="rule-quote">
                              “{step.decision.rule.quote}”
                            </blockquote>
                          </div>
                        </div>
                      )}

                      {/* Evidence IDs */}
                      {step.decision.evidence.length > 0 && (
                        <div>
                          <div className="decision-subhead">Evidence</div>
                          <div className="evidence-list">
                            {step.decision.evidence.map((ev, idx) => (
                              <span key={`${ev.id}-${idx}`} className="evidence-item">
                                <span className="mono">{ev.id}</span>
                                <span>{evidenceKindLabel(ev.kind)}</span>
                              </span>
                            ))}
                          </div>
                        </div>
                      )}

                      {/* Decision-level unsure notes */}
                      {step.decision.unsure.length > 0 && (
                        <div className="decision-unsure">
                          <strong>What we were unsure about</strong>
                          <ul>
                            {step.decision.unsure.map((u, idx) => (
                              <li key={idx}>{u}</li>
                            ))}
                          </ul>
                        </div>
                      )}

                      {/* Officer correction control */}
                      <div className="correction-bar">
                        {savedForStep ? (
                          <div className="correction-saved">
                            <strong>Marked wrong:</strong> {savedForStep.note}
                          </div>
                        ) : editingStepId === step.id ? (
                          <form
                            className="correction-form"
                            onSubmit={(e) => void handleSave(e, step.id)}
                          >
                            <label htmlFor={`correction-note-${step.id}`} className="field-label">
                              Why was this decision wrong?
                            </label>
                            <textarea
                              id={`correction-note-${step.id}`}
                              className="textarea"
                              value={noteText}
                              onChange={(e) => setNoteText(e.target.value)}
                              placeholder="Short note for the audit record and future scoring…"
                              rows={2}
                            />
                            {saveError && (
                              <span style={{ color: 'var(--lost)', fontSize: 'var(--text-small)' }}>
                                {saveError}
                              </span>
                            )}
                            <div className="correction-actions">
                              <button
                                type="submit"
                                className="btn btn-primary btn-small"
                                disabled={saving}
                              >
                                {saving ? 'Saving…' : 'Save note'}
                              </button>
                              <button
                                type="button"
                                className="btn btn-secondary btn-small"
                                onClick={() => {
                                  setEditingStepId(null);
                                  setNoteText('');
                                  setSaveError(null);
                                }}
                                disabled={saving}
                              >
                                Cancel
                              </button>
                            </div>
                          </form>
                        ) : (
                          <div>
                            <button
                              type="button"
                              className="btn btn-secondary btn-small"
                              onClick={() => {
                                setEditingStepId(step.id);
                                setNoteText('');
                                setSaveError(null);
                              }}
                            >
                              This decision was wrong
                            </button>
                          </div>
                        )}
                      </div>
                    </div>
                  )}
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </section>
  );
}
