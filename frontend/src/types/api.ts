export type BankCode = 'BCB' | 'DOEL' | 'NEON' | 'OHB' | 'SKY';

export const BANK_NAMES: Record<BankCode, string> = {
  BCB: 'Byte City Bank',
  DOEL: 'Doel Wallet',
  NEON: 'Neon Bank',
  OHB: 'Old Harbour Bank',
  SKY: 'Skyline Bank',
};

export const BANK_OPTIONS: { code: BankCode; name: string }[] = [
  { code: 'BCB', name: 'Byte City Bank' },
  { code: 'DOEL', name: 'Doel Wallet' },
  { code: 'NEON', name: 'Neon Bank' },
  { code: 'OHB', name: 'Old Harbour Bank' },
  { code: 'SKY', name: 'Skyline Bank' },
];

export type UserRole = 'ADMIN' | 'BANK';
export type UserStatus = 'PENDING' | 'APPROVED' | 'SUSPENDED';

export interface Me {
  role: UserRole;
  name: string;
  bank: BankCode | null;
  bankName: string | null;
  status: UserStatus;
}

export interface ApiErrorBody {
  error: string;
  message: string;
}

export type RunStatus = 'JOINING' | 'RUNNING' | 'ENDED';

export interface Run {
  runKey: string;
  runId: string;
  status: RunStatus;
  startedAt: string;
  endsAt: string;
  cityNow: string;
  secondsPerMinute: number;
  caseCount: number;
}

export type CaseType = 'THEFT' | 'RELEASE' | 'OTHER';
export type CaseStatus = 'CHECKING' | 'ACTING' | 'WAITING' | 'CLOSED';
export type CaseOutcome =
  | 'RECOVERED'
  | 'PARTIAL'
  | 'LOST'
  | 'REJECTED'
  | 'DUPLICATE'
  | 'RELEASED'
  | 'RELEASE_REFUSED';

export type CaseView = 'all' | 'urgent' | 'unsure' | 'open' | 'closed';

export interface CasesSummary {
  reported: number;
  frozen: number;
  cashedOut: number;
  protectedCount: number;
  openCount: number;
  urgentCount: number;
  unsureCount: number;
}

export interface CaseListItem {
  id: string;
  runKey: string;
  type: CaseType;
  title: string;
  openedAt: string;
  closedAt: string | null;
  status: CaseStatus;
  outcome: CaseOutcome | null;
  urgent: boolean;
  unsure: boolean;
  reported: number;
  frozen: number;
  moving: number;
  cashedOut: number;
  banks: BankCode[];
  lastStep: string;
  lastStepAt: string;
  llmCost: number;
}

export interface CasesResponse {
  summary: CasesSummary;
  cases: CaseListItem[];
}

export type CallerRelation = 'OWNER' | 'REPORTER' | 'UNKNOWN';
export type FileResult = 'MATCH' | 'MISMATCH' | 'UNREADABLE';

export interface CallerFile {
  id: string;
  name: string;
  result: FileResult;
  notes: string[];
}

export interface CaseCaller {
  name: string;
  relation: CallerRelation;
  message: string;
  files: CallerFile[];
}

export type MapNodeRole = 'VICTIM' | 'SUSPECT' | 'BYSTANDER' | 'CASH';
export type DecisionLevel = 'HIGH' | 'MEDIUM' | 'LOW';

export interface MapNode {
  id: string;
  bank: BankCode | 'CASH';
  label: string;
  owner: string | null;
  role: MapNodeRole;
  received: number;
  held: number;
  frozen: number;
  level: DecisionLevel | null;
}

export interface MapEdge {
  from: string;
  to: string;
  amount: number;
  at: string;
  ref: string;
}

export interface MoneyMapData {
  nodes: MapNode[];
  edges: MapEdge[];
}

export type StepKind =
  | 'MESSAGE'
  | 'LOOKUP'
  | 'ASK'
  | 'ANSWER'
  | 'DECISION'
  | 'ACTION'
  | 'RESULT'
  | 'RULE_CHANGE'
  | 'RECOVERY'
  | 'CLOSE';

export type StepState = 'DONE' | 'WAITING' | 'FAILED';

export interface DecisionSignal {
  text: string;
  points: number;
}

export interface DecisionRule {
  documentId: string;
  title: string;
  quote: string;
}

export interface DecisionEvidence {
  id: string;
  kind: string;
}

export interface StepDecision {
  level: DecisionLevel;
  score: number;
  reason: string;
  signals: DecisionSignal[];
  rule: DecisionRule | null;
  evidence: DecisionEvidence[];
  unsure: string[];
}

export interface CaseStep {
  id: number;
  at: string;
  kind: StepKind;
  title: string;
  result: string;
  state: StepState;
  decision: StepDecision | null;
  nodeIds?: string[]; // pending backend approval
}

export type FreezeKind = 'PERMANENT' | 'TEMPORARY';
export type FreezeStatus = 'STARTING' | 'ACTIVE' | 'UNDER_REVIEW' | 'RELEASED' | 'LAPSED';

export interface CaseFreeze {
  id: string;
  bank: BankCode;
  account: string;
  amount: number;
  kind: FreezeKind;
  status: FreezeStatus;
  endsAt: string | null;
}

export interface LinkedCase {
  id: string;
  reason: string;
}

export interface CaseReply {
  at: string;
  text: string;
}

export interface CaseCorrection {
  stepId: number;
  note: string;
}

export interface CaseDetail extends Omit<CaseListItem, 'unsure'> {
  sentence: string;
  caller: CaseCaller | null;
  map: MoneyMapData;
  steps: CaseStep[];
  freezes: CaseFreeze[];
  unsure: string[];
  linkedCases: LinkedCase[];
  replies: CaseReply[];
  reportToBank: string | null;
  llm: {
    cost: number;
    calls: number;
  };
  correction: CaseCorrection | null;
}

export interface FreezeListItem extends CaseFreeze {
  caseId: string;
  at: string;
}

export interface Notice {
  id: number;
  title: string;
  body: string;
  updatedAt: string;
}

export type DocumentKind = 'MANUAL' | 'CIRCULAR' | 'NOTICE';
export type DocumentState = 'IN_FORCE' | 'REPLACED' | 'NOT_YET' | 'NO_FORCE';

export interface DocumentItem {
  id: string;
  title: string;
  kind: DocumentKind;
  issued: string;
  effective: string;
  state: DocumentState;
  usedForFreezes: boolean;
}

export interface DocumentDetail extends DocumentItem {
  text: string;
}

export type AdminBankStatus = 'PENDING' | 'APPROVED' | 'SUSPENDED' | 'NOT_JOINED';

export interface AdminBank {
  bank: BankCode;
  name: string;
  status: AdminBankStatus;
  officer: string | null;
  email: string | null;
  requestedAt: string | null;
  cases: number;
}

export interface AdminActivityItem {
  at: string;
  caseId: string;
  bank: BankCode;
  text: string;
}

export type FailureState = 'RECOVERED' | 'RETRYING' | 'FAILED';

export interface AdminFailureItem {
  at: string;
  caseId: string;
  bank: BankCode;
  what: string;
  state: FailureState;
  next: string;
}

export interface AdminHealth {
  duplicatesIgnored: number;
  eventsRecovered: number;
  bankDownRetries: number;
  unknownResolved: number;
  restarts: number;
  failures: AdminFailureItem[];
}

export interface AdminCostByPurpose {
  purpose: string;
  calls: number;
  cost: number;
}

export interface AdminCostByCase {
  id: string;
  calls: number;
  cost: number;
}

export interface AdminCosts {
  total: number;
  calls: number;
  perCase: number;
  byPurpose: AdminCostByPurpose[];
  cases: AdminCostByCase[];
}
