import type { Customer, KpiSummary, LedgerEntry, PaymentMethod } from '$lib/types';

const API_BASE = '/api';

let authToken: string | null = null;


export function setToken(token: string | null | undefined): void {
  // Browser sessions use the HttpOnly SameSite cookie. Keep bearer tokens only
  // in memory for non-browser/legacy callers and remove any previously persisted copy.
  authToken = token || null;
  if (typeof window !== 'undefined') localStorage.removeItem('securepay_token');
}

export function getToken(): string | null {
  return authToken;
}

export function clearToken(): void {
  authToken = null;
  if (typeof window !== 'undefined') {
    localStorage.removeItem('securepay_token');
    localStorage.removeItem('securepay_dealer');
  }
}

function handleUnauthorized(): void {
  clearToken();
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    window.location.assign('/login');
  }
}

function headers(): Record<string, string> {
  const h: Record<string, string> = { 'Content-Type': 'application/json' };
  const token = getToken();
  if (token) h['Authorization'] = `Bearer ${token}`;
  return h;
}

/** Error thrown for non-2xx API responses; `code` carries machine-readable reasons (e.g. DUPLICATE_SUSPECTED). */
export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;
  constructor(message: string, status: number, code?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const res = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers: { ...headers(), ...(options.headers as Record<string, string> || {}) }
  });

  if (!res.ok) {
    if (res.status === 401) {
      handleUnauthorized();
    }
    const body = await res.json().catch(() => ({ error: res.statusText }));
    throw new ApiError(body.error || `Request failed: ${res.status}`, res.status, body.code);
  }

  return res.json();
}

export async function apiClient(url: string, options: RequestInit = {}): Promise<Response> {
  const res = await fetch(url, {
    ...options,
    headers: { ...headers(), ...(options.headers as Record<string, string> || {}) }
  });
  if (res.status === 401) {
    handleUnauthorized();
  }
  return res;
}

export function computeStatus(nextPaymentDueEpochMillis: number, now = Date.now()): 'ACTIVE' | 'WARNING' | 'LOCKED' {
  const DAY_MS = 24 * 60 * 60 * 1000;
  if (now >= nextPaymentDueEpochMillis) return 'LOCKED';
  if (nextPaymentDueEpochMillis - now <= DAY_MS) return 'WARNING';
  return 'ACTIVE';
}

export async function login(email: string, password: string): Promise<{ token?: string; dealer: { id: string; name: string; email: string; role: string; agencyId?: string | null; branchId?: string | null } }> {
  const result = await request<{ token?: string; dealer: { id: string; name: string; email: string; role: string; agencyId?: string | null; branchId?: string | null } }>('/auth/login', {
    method: 'POST',
    body: JSON.stringify({ email, password, client: 'web' })
  });
  setToken(result.token);
  return result;
}

export async function logout(): Promise<void> {
  try {
    await request('/auth/logout', { method: 'POST' });
  } finally {
    clearToken();
  }
}

export async function listCustomers(status?: string): Promise<Customer[]> {
  const params = status ? `?status=${status}` : '';
  return request<Customer[]>(`/accounts${params}`);
}

export async function getAccount(id: string): Promise<Customer> {
  return request<Customer>(`/accounts/${id}`);
}

export async function getAccountLocations(id: string): Promise<{
  latitude: number;
  longitude: number;
  accuracy: number | null;
  batteryLevel: number | null;
  timestamp: number;
}[]> {
  try {
    const data = await request<any>(`/accounts/${encodeURIComponent(id)}/location`);

    if (Array.isArray(data)) {
      return data
        .map((item) => ({
          latitude: Number(item.latitude ?? item.lat),
          longitude: Number(item.longitude ?? item.lng),
          accuracy: item.accuracy != null ? Number(item.accuracy) : null,
          batteryLevel: item.batteryLevel != null ? Number(item.batteryLevel) : (item.battery != null ? Number(item.battery) : null),
          timestamp: Number(item.timestamp)
        }))
        .filter((item) => Number.isFinite(item.latitude) && Number.isFinite(item.longitude));
    }

    if (data && typeof data === 'object') {
      if (data.available === false) return [];
      const latitude = Number(data.latitude ?? data.lat);
      const longitude = Number(data.longitude ?? data.lng);
      if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) return [];
      return [{
        latitude,
        longitude,
        accuracy: data.accuracy != null ? Number(data.accuracy) : null,
        batteryLevel: data.batteryLevel != null ? Number(data.batteryLevel) : (data.battery != null ? Number(data.battery) : null),
        timestamp: Number(data.timestamp)
      }];
    }

    return [];
  } catch (e) {
    console.warn('Location lookup failed', e);
    return [];
  }
}


export async function createAccount(data: {
  customerName: string;
  nationalId: string;
  phoneNumber: string;
  imei: string;
  planId?: string;
  dailyRate?: number;
  totalAmount?: number;
  termDays?: number;
  downPayment?: number;
  // M-KOPA style application payload (all optional server-side)
  customerPhoto?: string;
  nationalIdFront?: string;
  nationalIdBack?: string;
  idType?: string;
  nextOfKinName?: string;
  nextOfKinPhone?: string;
  nextOfKinRelation?: string;
  refereeName?: string;
  refereePhone?: string;
  guarantorName?: string;
  guarantorPhone?: string;
  guarantorIdNumber?: string;
  guarantorRelation?: string;
  consentTerms?: boolean;
  consentData?: boolean;
  customerSignature?: string;
  surname?: string;
  otherPhone?: string;
  dateOfBirth?: string;
  maritalStatus?: string;
  employmentStatus?: string;
  gender?: string;
  isCustomerUser?: boolean;
  region?: string;
  district?: string;
  physicalAddress?: string;
  preferredLanguage?: string;
  agreementText?: string;
}): Promise<Customer> {
  return request<Customer>('/accounts', {
    method: 'POST',
    body: JSON.stringify(data)
  });
}

export async function extendTimer(id: string, hours: number): Promise<Customer> {
  const account = await request<Customer>(`/accounts/${id}`);
  const currentDue = account.nextPaymentDueEpochMillis ?? Date.now();
  const extended = Math.max(Date.now(), currentDue) + hours * 60 * 60 * 1000;
  return request<Customer>(`/accounts/${id}`, {
    method: 'PATCH',
    body: JSON.stringify({ nextPaymentDue: extended })
  });
}

export async function reduceTimer(id: string, hours: number): Promise<Customer> {
  const account = await request<Customer>(`/accounts/${id}`);
  const currentDue = account.nextPaymentDueEpochMillis ?? Date.now();
  const reduced = Math.max(Date.now(), currentDue - hours * 60 * 60 * 1000);
  return request<Customer>(`/accounts/${id}`, {
    method: 'PATCH',
    body: JSON.stringify({ nextPaymentDue: reduced })
  });
}

export async function updateAccount(id: string, data: {
  customerName?: string;
  nationalId?: string;
  phoneNumber?: string;
  dailyRate?: number;
  totalLoanAmount?: number;
  termDays?: number;
  isStolen?: boolean;
  customerPhoto?: string | null;
  nationalIdFront?: string | null;
  nationalIdBack?: string | null;
}): Promise<Customer> {
  return request<Customer>(`/accounts/${id}`, {
    method: 'PATCH',
    body: JSON.stringify(data)
  });
}

export async function forceRemoteLock(id: string): Promise<Customer> {
  return request<Customer>(`/accounts/${id}/force-lock`, { method: 'POST' });
}

export async function deleteAccount(id: string): Promise<{ success: boolean; id: string; deviceId?: string }> {
  return request<{ success: boolean; id: string; deviceId?: string }>(`/accounts/${id}`, { method: 'DELETE' });
}

export async function forceRemoteUnlock(id: string): Promise<Customer> {
  return request<Customer>(`/accounts/${id}/force-unlock`, { method: 'POST' });
}

export async function approveRelease(id: string, allowEarlyRelease = false, note?: string): Promise<Customer> {
  return request<Customer>(`/accounts/${id}/release`, {
    method: 'POST',
    body: JSON.stringify({ allowEarlyRelease, note })
  });
}

export interface EmergencyReleaseGrantView {
  id: string;
  accountId: string;
  imei: string;
  deviceId: string | null;
  reason: string;
  createdBy: string | null;
  createdByName: string | null;
  createdAt: number;
  expiresAt: number | null;
}

export async function listEmergencyReleases(): Promise<EmergencyReleaseGrantView[]> {
  const result = await request<{ grants: EmergencyReleaseGrantView[] }>('/admin/emergency-release');
  return result.grants || [];
}

export async function grantEmergencyRelease(input: {
  imei: string;
  accountId?: string;
  reason?: string;
}): Promise<EmergencyReleaseGrantView> {
  const result = await request<{ success: boolean; grant: EmergencyReleaseGrantView }>('/admin/emergency-release', {
    method: 'POST',
    body: JSON.stringify(input)
  });
  return result.grant;
}

export async function revokeEmergencyRelease(imei: string): Promise<void> {
  await request('/admin/emergency-release', {
    method: 'DELETE',
    body: JSON.stringify({ imei })
  });
}

export async function pushCustomerUpdate(): Promise<{
  accepted: boolean;
  topic: string;
  versionCode: number;
  versionName: string;
}> {
  return request('/admin/push-customer-update', {
    method: 'POST'
  });
}

export async function recordPayment(data: {
  accountId: string;
  amount: number;
  method: string;
  reference?: string;
  /** One key per payment form: retries / double clicks of the same form credit once. */
  idempotencyKey?: string;
  /** Set after the user confirms a near-identical payment really is a second one. */
  confirmDuplicate?: boolean;
}): Promise<{ payment: { id: string }; account: Customer; duplicate?: boolean }> {
  return request('/payments', {
    method: 'POST',
    headers: data.idempotencyKey ? { 'Idempotency-Key': data.idempotencyKey } : undefined,
    body: JSON.stringify(data)
  });
}

export interface DuplicatePayment {
  id: string;
  amount: number;
  method: string;
  reference: string | null;
  recordedBy: string;
  recordedByName: string | null;
  createdAtMillis: number;
}

export interface DuplicateGroup {
  kind: 'exact' | 'suspected';
  accountId: string;
  customerName: string;
  imei: string | null;
  keep: DuplicatePayment;
  extras: DuplicatePayment[];
  excessAmount: number;
}

export interface DuplicateReport {
  groups: DuplicateGroup[];
  summary: { exactGroups: number; suspectedGroups: number; exactExcess: number; suspectedExcess: number };
}

export interface VoidReport {
  ok: boolean;
  voided: number;
  balanceCorrected: number;
  warnings: { accountId: string; warning: string }[];
  failed: { paymentId: string; error: string }[];
}

export async function listDuplicatePayments(accountId?: string): Promise<DuplicateReport> {
  const qs = accountId ? `?accountId=${encodeURIComponent(accountId)}` : '';
  return request(`/payments/duplicates${qs}`);
}

export async function fixExactDuplicatePayments(): Promise<VoidReport> {
  return request('/payments/duplicates', { method: 'POST', body: JSON.stringify({ action: 'fix-exact' }) });
}

export async function voidDuplicatePayments(paymentIds: string[], reason?: string): Promise<VoidReport> {
  return request('/payments/duplicates', { method: 'POST', body: JSON.stringify({ action: 'void', paymentIds, reason }) });
}

export async function listLedger(method?: string, accountId?: string): Promise<LedgerEntry[]> {
  const params = new URLSearchParams();
  if (method) params.set('method', method);
  if (accountId) params.set('accountId', accountId);
  const qs = params.toString();
  return request<LedgerEntry[]>(`/ledger${qs ? `?${qs}` : ''}`);
}

export async function getKpis(): Promise<KpiSummary> {
  return request<KpiSummary>('/kpis');
}

export interface ProductModel {
  id: string;
  name: string;
  model: string;
  description?: string | null;
  totalAmount: number;
  downPayment: number;
  dailyRate: number;
  termDays: number;
  isActive: boolean;
  createdAt: number;
  updatedAt: number;
}
export async function listProductModels(): Promise<ProductModel[]> { return request('/product-models'); }
export async function createProductModel(data: { name: string; model: string; description?: string; totalAmount: number; downPayment: number; dailyRate: number; termDays: number }): Promise<ProductModel> {
  return request('/product-models', { method: 'POST', body: JSON.stringify(data) });
}
export async function updateProductModel(id: string, data: Partial<{ name: string; model: string; description: string; totalAmount: number; downPayment: number; dailyRate: number; termDays: number; isActive: boolean }>): Promise<ProductModel> {
  return request(`/product-models/${id}`, { method: 'PATCH', body: JSON.stringify(data) });
}
export async function deleteProductModel(id: string): Promise<{ success: boolean }> { return request(`/product-models/${id}`, { method: 'DELETE' }); }

// ---- Org controls: agencies / branches / agents (full admin CRUD) ----
export async function updateAgency(id: string, data: { name?: string; phone?: string; region?: string; isActive?: boolean; ownerId?: string }): Promise<{ id: string; name: string; isActive: boolean }> {
  return request(`/agencies/${id}`, { method: 'PATCH', body: JSON.stringify(data) });
}
export async function deleteAgency(id: string): Promise<{ success: boolean }> {
  return request(`/agencies/${id}`, { method: 'DELETE' });
}
export async function updateBranch(id: string, data: { name?: string; address?: string; phone?: string; agencyId?: string; isActive?: boolean; adminId?: string | null }): Promise<{ id: string; name: string; isActive: boolean }> {
  return request(`/branches/${id}`, { method: 'PATCH', body: JSON.stringify(data) });
}
export async function deleteBranch(id: string): Promise<{ success: boolean }> {
  return request(`/branches/${id}`, { method: 'DELETE' });
}
export interface AgentRow {
  id: string;
  name: string;
  email: string;
  phone: string | null;
  branchId?: string | null;
  branchName?: string | null;
  agencyId?: string | null;
  agencyName?: string | null;
  isApproved: boolean;
  createdAt: number;
  salesCount: number;
  totalRevenue: number;
}
export async function updateAgent(id: string, data: { name?: string; phone?: string; branchId?: string; isApproved?: boolean }): Promise<{ id: string; isApproved: boolean }> {
  return request(`/agents/${id}`, { method: 'PATCH', body: JSON.stringify(data) });
}
export async function deleteAgent(id: string): Promise<{ success: boolean }> {
  return request(`/agents/${id}`, { method: 'DELETE' });
}
export async function assignDevice(id: string, agentId: string | null): Promise<{ success: boolean; assignedTo: string | null }> {
  if (agentId) return request(`/devices/${id}/assign`, { method: 'POST', body: JSON.stringify({ agentId }) });
  return request(`/devices/${id}/assign`, { method: 'POST', body: JSON.stringify({ unassign: true }) });
}
export interface DownPaymentSubmission {
  id: string;
  accountId: string;
  deviceId: string;
  agentId: string;
  agentName?: string | null;
  customerName: string;
  imei: string;
  model: string;
  amount: number;
  status: 'pending' | 'confirmed' | 'rejected' | 'cancelled';
  method: string;
  submittedAt: number;
  confirmedBy?: string | null;
  confirmedAt?: number | null;
}
export async function listDownPayments(status?: string): Promise<DownPaymentSubmission[]> {
  const qs = status ? `?status=${status}` : '';
  return request(`/down-payments${qs}`);
}
export async function submitDownPayment(data: { accountId: string; amount: number; reference?: string }): Promise<{ id: string; accountId: string; amount: number; status: string; submittedAt: number }> {
  return request('/down-payments', { method: 'POST', body: JSON.stringify(data) });
}
export async function confirmDownPayment(id: string, note?: string): Promise<{ id: string; status: string }> {
  return request(`/down-payments/${id}`, { method: 'POST', body: JSON.stringify({ action: 'confirm', note }) });
}
export async function rejectDownPayment(id: string, note?: string): Promise<{ id: string; status: string }> {
  return request(`/down-payments/${id}`, { method: 'POST', body: JSON.stringify({ action: 'reject', note }) });
}

export interface InventoryDevice {
  id: string;
  imei: string;
  model: string;
  status: string;
  createdAt: number;
  customerName: string | null;
  soldAt: number | null;
  registeredByName?: string | null;
  registrationLat?: number | null;
  registrationLng?: number | null;
  registrationAccuracy?: number | null;
  productModelId?: string | null;
  productName?: string | null;
  assignedTo?: string | null;
  assignedToName?: string | null;
  assignedAt?: number | null;
  totalAmount?: number | null;
  downPayment?: number | null;
  dailyRate?: number | null;
  termDays?: number | null;
}

export async function listDevices(): Promise<InventoryDevice[]> {
  return request('/devices');
}

export async function addDevice(imei: string, model: string, opts: { productModelId?: string; totalAmount?: number; downPayment?: number; dailyRate?: number; termDays?: number; assignedTo?: string } = {}): Promise<{ id: string; imei: string; model: string; status: string }> {
  return request('/devices', {
    method: 'POST',
    body: JSON.stringify({ imei, model, productModelId: opts.productModelId, totalAmount: opts.totalAmount, downPayment: opts.downPayment, dailyRate: opts.dailyRate, termDays: opts.termDays, assignedTo: opts.assignedTo })
  });
}

export async function deleteDevice(id: string, force = false): Promise<{ success: boolean; id: string }> {
  const qs = force ? '?force=true' : '';
  return request<{ success: boolean; id: string }>(`/devices/${id}${qs}`, { method: 'DELETE' });
}

export async function listPlans(): Promise<{ id: string; name: string; termDays: number; totalAmount: number; dailyRate: number; minDownPayment: number }[]> {
  return request('/plans');
}

export async function deviceCheck(imei: string): Promise<{
  enrolled: boolean;
  imei: string;
  deviceModel?: string;
  status?: string;
  accountId?: string;
  customerName?: string;
  nextPaymentDue?: number;
  dailyRate?: number;
}> {
  return request(`/device/check?imei=${encodeURIComponent(imei)}`);
}

export async function deviceHeartbeat(imei: string): Promise<{
  enrolled: boolean;
  status: string;
  nextPaymentDue: number;
  dailyRate: number;
  amountPaid: number;
  totalLoanAmount: number;
  remainingBalance: number;
  serverTime: number;
}> {
  return request('/device/heartbeat', {
    method: 'POST',
    body: JSON.stringify({ imei })
  });
}
export interface SecurityPolicy {
  version: number;
  frpEnabled: boolean;
  frpAccountIds: string[];
  blockFactoryReset: boolean;
  blockSafeBoot: boolean;
  blockDeveloperOptions: boolean;
  blockUnknownSources: boolean;
  blockAccountModification: boolean;
}

export async function getSecurityPolicy(): Promise<SecurityPolicy> {
  return request<SecurityPolicy>('/security-policy');
}

export async function updateSecurityPolicy(frpAccountIds: string[]): Promise<SecurityPolicy> {
  return request<SecurityPolicy>('/security-policy', {
    method: 'PUT',
    body: JSON.stringify({ frpAccountIds })
  });
}

export interface DeviceLog {
  id: number;
  tag: string;
  message: string;
  level: string;
  time: number;
  account_id: string | null;
  imei: string | null;
  device_model: string | null;
  customer_name: string | null;
}

export interface ActivityRow {
  id: string;
  actorId: string;
  actorName: string;
  actorRole: string;
  action: string;
  details: string;
  customerName: string | null;
  accountId: string | null;
  imei: string | null;
  branchName: string | null;
  latitude: number | null;
  longitude: number | null;
  createdAt: number;
}

export async function listActivity(opts: { limit?: number; action?: string; q?: string } = {}): Promise<ActivityRow[]> {
  const params = new URLSearchParams();
  if (opts.limit) params.set('limit', String(opts.limit));
  if (opts.action) params.set('action', opts.action);
  if (opts.q) params.set('q', opts.q);
  const qs = params.toString();
  return request<ActivityRow[]>(`/activity${qs ? `?${qs}` : ''}`);
}

export async function listDeviceLogs(): Promise<DeviceLog[]> {
  return request<DeviceLog[]>('/device/logs');
}

export async function clearDeviceLogs(): Promise<{ success: boolean }> {
  return request<{ success: boolean }>('/device/logs', { method: 'DELETE' });
}

export interface QrProvisionResult {
  token: string;
  activationCode: string;
  qrPayload: string;
  qrPayloadVersion: number;
  expiresAt: number;
  apk: { versionName: string; versionCode: number; updatedAt: number };
  securityPolicy: { frpEnabled: boolean; frpAccountCount: number; version: number };
  account: { id: string; customerName: string };
  device: { imei: string; model: string };
}

export async function generateQr(data: {
  imei: string;
  wifiSsid?: string;
  wifiPassword?: string;
}): Promise<QrProvisionResult> {
  return request<QrProvisionResult>('/provisioning/qr', {
    method: 'POST',
    body: JSON.stringify(data)
  });
}

export interface ProvisionToken {
  id: string;
  activationCode: string;
  status: string;
  wifiSsid: string | null;
  createdAt: number;
  expiresAt: number;
  provisionedAt: number | null;
  activatedAt: number | null;
  accountId: string;
  deviceId: string;
  imei: string;
  deviceModel: string;
  customerName: string;
  qrPayload?: string;
}

export async function getProvisionToken(tokenId: string): Promise<ProvisionToken> {
  return request<ProvisionToken>(`/provisioning/qr/${encodeURIComponent(tokenId)}`);
}

