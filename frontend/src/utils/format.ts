import {
  BANK_NAMES,
  BankCode,
  CaseOutcome,
  CaseStatus,
  CallerRelation,
  DecisionLevel,
  FileResult,
  FreezeStatus,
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

export function formatCityTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const hh = String(d.getUTCHours()).padStart(2, '0');
  const mm = String(d.getUTCMinutes()).padStart(2, '0');
  return `${hh}:${mm}`;
}

export function formatCityDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  const day = d.getUTCDate();
  const mon = months[d.getUTCMonth()];
  const hh = String(d.getUTCHours()).padStart(2, '0');
  const mm = String(d.getUTCMinutes()).padStart(2, '0');
  return `${day} ${mon}, ${hh}:${mm}`;
}

export function minutesRemaining(endsAt: string | null, cityNow: string | null): number | null {
  if (!endsAt || !cityNow) return null;
  const end = new Date(endsAt).getTime();
  const now = new Date(cityNow).getTime();
  if (Number.isNaN(end) || Number.isNaN(now)) return null;
  return Math.max(0, Math.round((end - now) / 60000));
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
