import {
  AdminBankStatus,
  BANK_NAMES,
  BankCode,
  CaseOutcome,
  CaseStatus,
  CallerRelation,
  DecisionLevel,
  DocumentKind,
  DocumentState,
  FailureState,
  FileResult,
  FreezeStatus,
  Run,
  RunStatus,
  StepKind,
} from '../types/api';

const takaFormatter = new Intl.NumberFormat('en-IN');

export function formatTk(amount: number): string {
  return `${takaFormatter.format(Math.round(amount))} Tk`;
}

export function formatNumber(n: number): string {
  return takaFormatter.format(Math.round(n));
}

export function formatUsd(cost: number): string {
  if (cost === 0) return '$0.00';
  if (cost < 0.01) return `$${cost.toFixed(4)}`;
  return `$${cost.toFixed(4)}`;
}

const cityClock = new Intl.DateTimeFormat('en-US', {
  timeZone: 'Asia/Dhaka',
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

function cityParts(d: Date): Record<string, string> {
  return Object.fromEntries(cityClock.formatToParts(d).map((p) => [p.type, p.value]));
}

export function formatCityTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const { hour, minute } = cityParts(d);
  return `${hour}:${minute}`;
}

export function formatCityDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const { day, month, hour, minute } = cityParts(d);
  return `${day} ${month}, ${hour}:${minute}`;
}

export function minutesRemaining(endsAt: string | null, cityNow: string | null): number | null {
  if (!endsAt || !cityNow) return null;
  const end = new Date(endsAt).getTime();
  const now = new Date(cityNow).getTime();
  if (Number.isNaN(end) || Number.isNaN(now)) return null;
  return Math.max(0, Math.round((end - now) / 60000));
}

export interface CityCountdown {
  remainingCitySeconds: number;
  remainingCityMinutes: number;
  label: string;
  urgent: boolean;
}

export function computeCityCountdown(
  endsAt: string | null,
  run: Run | null,
  runsFetchedAt: number,
  nowMs: number
): CityCountdown | null {
  if (!endsAt || !run) return null;
  const endMs = Date.parse(endsAt);
  const baseCityNowMs = Date.parse(run.cityNow);
  if (Number.isNaN(endMs) || Number.isNaN(baseCityNowMs)) return null;

  let currentCityNowMs = baseCityNowMs;
  if (run.status === 'RUNNING' && run.secondsPerMinute > 0) {
    const elapsedRealSec = Math.max(0, (nowMs - runsFetchedAt) / 1000);
    const elapsedCityMs = (elapsedRealSec / run.secondsPerMinute) * 60_000;
    currentCityNowMs += elapsedCityMs;
  }

  const remainingCitySeconds = Math.max(0, Math.floor((endMs - currentCityNowMs) / 1000));
  const remainingCityMinutes = Math.ceil(remainingCitySeconds / 60);
  const mins = Math.floor(remainingCitySeconds / 60);
  const secs = remainingCitySeconds % 60;
  const label =
    remainingCitySeconds === 0
      ? 'Ended'
      : `${mins}m ${String(secs).padStart(2, '0')}s city time`;

  return {
    remainingCitySeconds,
    remainingCityMinutes,
    label,
    urgent: remainingCitySeconds > 0 && remainingCityMinutes <= 10,
  };
}

export function bankName(code: BankCode | 'CASH' | string): string {
  if (code === 'CASH') return 'Cash';
  return BANK_NAMES[code as BankCode] ?? code;
}

export function statusLabel(status: CaseStatus): string {
  switch (status) {
    case 'CHECKING':
      return 'Checking';
    case 'ACTING':
      return 'Acting';
    case 'WAITING':
      return 'Waiting';
    case 'CLOSED':
      return 'Closed';
  }
}

export function outcomeLabel(outcome: CaseOutcome): string {
  switch (outcome) {
    case 'RECOVERED':
      return 'Recovered';
    case 'PARTIAL':
      return 'Partly recovered';
    case 'LOST':
      return 'Lost';
    case 'REJECTED':
      return 'Not a theft';
    case 'DUPLICATE':
      return 'Duplicate';
    case 'RELEASED':
      return 'Released';
    case 'RELEASE_REFUSED':
      return 'Freeze kept';
  }
}

export function runStatusLabel(status: RunStatus): string {
  switch (status) {
    case 'JOINING':
      return 'Joining';
    case 'RUNNING':
      return 'Active';
    case 'ENDED':
      return 'Ended';
  }
}

export function levelLabel(level: DecisionLevel): string {
  switch (level) {
    case 'HIGH':
      return 'High';
    case 'MEDIUM':
      return 'Medium';
    case 'LOW':
      return 'Low';
  }
}

export function relationLabel(rel: CallerRelation): string {
  switch (rel) {
    case 'OWNER':
      return 'Account owner';
    case 'REPORTER':
      return 'Reported for another';
    case 'UNKNOWN':
      return 'Not verified';
  }
}

export function fileResultLabel(res: FileResult): string {
  switch (res) {
    case 'MATCH':
      return 'Matches records';
    case 'MISMATCH':
      return 'Disagrees with records';
    case 'UNREADABLE':
      return 'Could not read';
  }
}

export function freezeStatusLabel(status: FreezeStatus): string {
  switch (status) {
    case 'STARTING':
      return 'Starting';
    case 'ACTIVE':
      return 'Active';
    case 'UNDER_REVIEW':
      return 'Under review';
    case 'RELEASED':
      return 'Released';
    case 'LAPSED':
      return 'Lapsed';
  }
}

export function stepKindLabel(kind: StepKind): string {
  switch (kind) {
    case 'MESSAGE':
      return 'Message';
    case 'LOOKUP':
      return 'Check';
    case 'ASK':
      return 'Asked caller';
    case 'ANSWER':
      return 'Answer';
    case 'DECISION':
      return 'Decision';
    case 'ACTION':
      return 'Action';
    case 'RESULT':
      return 'Result';
    case 'RULE_CHANGE':
      return 'Rule change';
    case 'RECOVERY':
      return 'Recovery';
    case 'CLOSE':
      return 'Closed';
  }
}

export function evidenceKindLabel(kind: string): string {
  switch (kind.toUpperCase()) {
    case 'TRACE':
      return 'Trace';
    case 'ACCOUNT':
    case 'ACCOUNT_CHECK':
      return 'Account check';
    case 'STATEMENT':
      return 'Statement';
    case 'APPROVAL':
      return 'Approval';
    case 'FILE':
      return 'Caller file';
    default:
      return kind;
  }
}

export function documentKindLabel(kind: DocumentKind): string {
  switch (kind) {
    case 'MANUAL':
      return 'Manual';
    case 'CIRCULAR':
      return 'Circular';
    case 'NOTICE':
      return 'Notice';
  }
}

export function documentStateLabel(state: DocumentState): string {
  switch (state) {
    case 'IN_FORCE':
      return 'In force';
    case 'REPLACED':
      return 'Replaced';
    case 'NOT_YET':
      return 'Not yet in force';
    case 'NO_FORCE':
      return 'No force';
  }
}

export function adminBankStatusLabel(status: AdminBankStatus): string {
  switch (status) {
    case 'PENDING':
      return 'Pending approval';
    case 'APPROVED':
      return 'Approved';
    case 'SUSPENDED':
      return 'Suspended';
    case 'NOT_JOINED':
      return 'Not joined';
  }
}

export function failureStateLabel(state: FailureState): string {
  switch (state) {
    case 'RECOVERED':
      return 'Recovered';
    case 'RETRYING':
      return 'Retrying';
    case 'FAILED':
      return 'Failed';
  }
}

export function costPurposeLabel(purpose: string): string {
  switch (purpose) {
    case 'READ_MESSAGE':
      return 'Read customer message';
    case 'READ_PDF':
      return 'Read attached PDF';
    case 'ANSWER_QUESTION':
      return 'Answer customer question';
    case 'RULE_CHANGE':
      return 'Parse rule change';
    default:
      return purpose
        .toLowerCase()
        .replace(/_/g, ' ')
        .replace(/^\w/, (c) => c.toUpperCase());
  }
}
