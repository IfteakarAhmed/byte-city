import {
  AdminActivityItem,
  AdminBank,
  AdminCosts,
  AdminHealth,
  ApiErrorBody,
  BankCode,
  CaseCorrection,
  CaseDetail,
  CasesResponse,
  CaseView,
  DocumentDetail,
  DocumentItem,
  FreezeListItem,
  Me,
  Notice,
  Run,
} from '../types/api';
import {
  mockApproveBank,
  mockCreateNotice,
  mockDeleteNotice,
  mockGetAdminActivity,
  mockGetAdminBanks,
  mockGetAdminCosts,
  mockGetAdminHealth,
  mockGetCase,
  mockGetCases,
  mockGetDocument,
  mockGetDocuments,
  mockGetFreezes,
  mockGetMe,
  mockGetNotices,
  mockGetRuns,
  mockLogin,
  mockLogout,
  mockSignup,
  mockSubmitCorrection,
  mockSuspendBank,
  mockUpdateNotice,
} from './mockData';

export const IS_MOCK = import.meta.env.VITE_MOCK === '1';

export class ApiError extends Error {
  status: number;
  code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  if (method !== 'GET' && method !== 'HEAD') {
    headers.set('X-Requested-With', 'portal');
  }
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const res = await fetch(path, {
    ...init,
    method,
    headers,
    credentials: 'same-origin',
  });

  if (res.status === 204) {
    return undefined as T;
  }

  if (!res.ok) {
    let code = 'REQUEST_FAILED';
    let message = `Request failed (${res.status})`;
    try {
      const body = (await res.json()) as Partial<ApiErrorBody>;
      if (body.error) code = body.error;
      if (body.message) message = body.message;
    } catch {
      // keep default error message
    }
    throw new ApiError(res.status, code, message);
  }

  return (await res.json()) as T;
}

export async function getMe(): Promise<Me> {
  if (IS_MOCK) {
    const me = mockGetMe();
    if (!me) {
      throw new ApiError(401, 'NOT_SIGNED_IN', 'Please sign in.');
    }
    return me;
  }
  return request<Me>('/api/auth/me');
}

export async function login(email: string, password: string): Promise<Me> {
  if (IS_MOCK) {
    if (!email.trim() || !password) {
      throw new ApiError(400, 'INVALID_CREDENTIALS', 'Enter your email and password.');
    }
    return mockLogin(email, password);
  }
  return request<Me>('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password }),
  });
}

export async function signup(input: {
  bank: BankCode;
  name: string;
  email: string;
  password: string;
}): Promise<Me> {
  if (IS_MOCK) {
    return mockSignup(input);
  }
  return request<Me>('/api/auth/signup', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export async function logout(): Promise<void> {
  if (IS_MOCK) {
    mockLogout();
    return;
  }
  await request<void>('/api/auth/logout', { method: 'POST' });
}

export async function getRuns(): Promise<Run[]> {
  if (IS_MOCK) {
    return mockGetRuns();
  }
  return request<Run[]>('/api/runs');
}

export async function getCases(runKey?: string, view: CaseView = 'all'): Promise<CasesResponse> {
  if (IS_MOCK) {
    return mockGetCases(runKey, view);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  params.set('view', view);
  return request<CasesResponse>(`/api/cases?${params.toString()}`);
}

export async function getCaseDetail(id: string, runKey?: string): Promise<CaseDetail> {
  if (IS_MOCK) {
    const found = mockGetCase(id, runKey);
    if (!found) {
      throw new ApiError(404, 'NOT_FOUND', 'Case not found.');
    }
    return structuredClone(found);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<CaseDetail>(`/api/cases/${encodeURIComponent(id)}${qs ? `?${qs}` : ''}`);
}

export async function submitCorrection(
  caseId: string,
  stepId: number,
  note: string,
  runKey?: string
): Promise<CaseCorrection> {
  if (IS_MOCK) {
    return mockSubmitCorrection(caseId, stepId, note, runKey);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<CaseCorrection>(
    `/api/cases/${encodeURIComponent(caseId)}/correction${qs ? `?${qs}` : ''}`,
    {
      method: 'POST',
      body: JSON.stringify({ stepId, note }),
    }
  );
}

export async function getFreezes(runKey?: string): Promise<FreezeListItem[]> {
  if (IS_MOCK) {
    return mockGetFreezes(runKey);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<FreezeListItem[]>(`/api/freezes${qs ? `?${qs}` : ''}`);
}

export async function getNotices(): Promise<Notice[]> {
  if (IS_MOCK) {
    return mockGetNotices();
  }
  return request<Notice[]>('/api/notices');
}

export async function createNotice(input: { title: string; body: string }): Promise<Notice> {
  if (IS_MOCK) {
    return mockCreateNotice(input);
  }
  return request<Notice>('/api/notices', {
    method: 'POST',
    body: JSON.stringify(input),
  });
}

export async function updateNotice(
  id: number,
  input: { title: string; body: string }
): Promise<Notice> {
  if (IS_MOCK) {
    return mockUpdateNotice(id, input);
  }
  return request<Notice>(`/api/notices/${id}`, {
    method: 'PUT',
    body: JSON.stringify(input),
  });
}

export async function deleteNotice(id: number): Promise<void> {
  if (IS_MOCK) {
    mockDeleteNotice(id);
    return;
  }
  await request<void>(`/api/notices/${id}`, { method: 'DELETE' });
}

export async function getDocuments(): Promise<DocumentItem[]> {
  if (IS_MOCK) {
    return mockGetDocuments();
  }
  return request<DocumentItem[]>('/api/documents');
}

export async function getDocumentDetail(id: string): Promise<DocumentDetail> {
  if (IS_MOCK) {
    const doc = mockGetDocument(id);
    if (!doc) {
      throw new ApiError(404, 'NOT_FOUND', 'Document not found.');
    }
    return doc;
  }
  return request<DocumentDetail>(`/api/documents/${encodeURIComponent(id)}`);
}

export async function getAdminBanks(): Promise<AdminBank[]> {
  if (IS_MOCK) {
    return mockGetAdminBanks();
  }
  return request<AdminBank[]>('/api/admin/banks');
}

export async function approveBank(bank: BankCode): Promise<AdminBank> {
  if (IS_MOCK) {
    return mockApproveBank(bank);
  }
  return request<AdminBank>(`/api/admin/banks/${encodeURIComponent(bank)}/approve`, {
    method: 'POST',
  });
}

export async function suspendBank(bank: BankCode): Promise<AdminBank> {
  if (IS_MOCK) {
    return mockSuspendBank(bank);
  }
  return request<AdminBank>(`/api/admin/banks/${encodeURIComponent(bank)}/suspend`, {
    method: 'POST',
  });
}

export async function getAdminActivity(runKey?: string): Promise<AdminActivityItem[]> {
  if (IS_MOCK) {
    return mockGetAdminActivity(runKey);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<AdminActivityItem[]>(`/api/admin/activity${qs ? `?${qs}` : ''}`);
}

export async function getAdminHealth(runKey?: string): Promise<AdminHealth> {
  if (IS_MOCK) {
    return mockGetAdminHealth(runKey);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<AdminHealth>(`/api/admin/health${qs ? `?${qs}` : ''}`);
}

export async function getAdminCosts(runKey?: string): Promise<AdminCosts> {
  if (IS_MOCK) {
    return mockGetAdminCosts(runKey);
  }
  const params = new URLSearchParams();
  if (runKey) params.set('run', runKey);
  const qs = params.toString();
  return request<AdminCosts>(`/api/admin/costs${qs ? `?${qs}` : ''}`);
}
