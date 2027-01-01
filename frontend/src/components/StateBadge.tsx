import { CaseOutcome, CaseStatus, DecisionLevel, FileResult, FreezeStatus, RunStatus } from '../types/api';
import {
  fileResultLabel,
  freezeStatusLabel,
  levelLabel,
  outcomeLabel,
  runStatusLabel,
  statusLabel,
} from '../utils/format';

export function CaseStatusTag({ status }: { status: CaseStatus }) {
  return <span className="tag tag-neutral">{statusLabel(status)}</span>;
}

export function CaseOutcomeTag({ outcome }: { outcome: CaseOutcome }) {
  let tone = 'tag-neutral';
  switch (outcome) {
    case 'RECOVERED':
      tone = 'tag-frozen';
      break;
    case 'LOST':
      tone = 'tag-lost';
      break;
    case 'RELEASED':
      tone = 'tag-safe';
      break;
    case 'RELEASE_REFUSED':
      tone = 'tag-frozen';
      break;
    case 'PARTIAL':
    case 'REJECTED':
    case 'DUPLICATE':
      tone = 'tag-neutral';
      break;
  }
  return <span className={`tag ${tone}`}>{outcomeLabel(outcome)}</span>;
}

export function RunStatusTag({ status }: { status: RunStatus }) {
  const tone =
    status === 'RUNNING' ? 'tag-safe' : status === 'JOINING' ? 'tag-moving' : 'tag-neutral';
  return <span className={`tag ${tone}`}>{runStatusLabel(status)}</span>;
}

export function DecisionLevelTag({ level, score }: { level: DecisionLevel; score?: number }) {
  const tone = level === 'HIGH' ? 'tag-frozen' : level === 'MEDIUM' ? 'tag-moving' : 'tag-safe';
  const scoreText =
    score !== undefined ? ` (${score > 0 ? `+${score}` : score})` : '';
  return (
    <span className={`tag num ${tone}`}>
      {levelLabel(level)}
      {scoreText}
    </span>
  );
}

export function FileResultTag({ result }: { result: FileResult }) {
  const tone = result === 'MISMATCH' ? 'tag-lost' : 'tag-neutral';
  return <span className={`tag ${tone}`}>{fileResultLabel(result)}</span>;
}

export function FreezeStatusTag({ status }: { status: FreezeStatus }) {
  const tone =
    status === 'ACTIVE'
      ? 'tag-frozen'
      : status === 'STARTING' || status === 'UNDER_REVIEW'
        ? 'tag-moving'
        : status === 'RELEASED'
          ? 'tag-safe'
          : 'tag-lost';
  return <span className={`tag ${tone}`}>{freezeStatusLabel(status)}</span>;
}
