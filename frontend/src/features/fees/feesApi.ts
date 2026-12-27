import { apiFetch } from '../../shared/api/apiClient';
import type { PageResponse } from '../../shared/auth/authApi';

export type BillingFrequency = 'MONTHLY' | 'ONE_TIME';
export type ProrationPolicy = 'FULL_MONTH' | 'PRO_RATA_DAILY';
export type DiscountType = 'FLAT' | 'PERCENTAGE' | 'EXEMPTION';
export type InvoiceStatus =
  | 'DRAFT'
  | 'ISSUED'
  | 'PARTIALLY_PAID'
  | 'PAID'
  | 'OVERDUE'
  | 'WAIVED'
  | 'VOID';
export type ReminderStage = 'NONE' | 'UPCOMING' | 'DUE_DATE' | 'OVERDUE';
export type PaymentMethod = 'CASH' | 'UPI' | 'BANK_TRANSFER' | 'CHEQUE' | 'CARD';
export type VerificationStatus = 'PENDING_VERIFICATION' | 'VERIFIED' | 'REJECTED';
export type AdjustmentType = 'REFUND' | 'REVERSAL' | 'WAIVER' | 'LATE_FEE' | 'MANUAL_CREDIT';
export type ReminderStatus = 'QUEUED' | 'SENT' | 'SKIPPED' | 'CANCELLED';

export interface FeeStructureDto {
  id: string;
  batchId?: string | null;
  batchName?: string | null;
  code: string;
  name: string;
  billingFrequency: BillingFrequency;
  amount: number;
  dueDayOfMonth: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  prorationPolicy: ProrationPolicy;
  lateFeeAmount: number;
  lateFeeGraceDays: number;
  active: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface StudentFeeDiscountDto {
  id: string;
  studentId: string;
  studentName: string;
  batchId?: string | null;
  batchName?: string | null;
  discountType: DiscountType;
  discountValue: number;
  reason: string;
  effectiveFrom: string;
  effectiveTo?: string | null;
  active: boolean;
  createdAt: string;
}

export interface InvoiceItemDto {
  id: string;
  feeStructureId?: string | null;
  batchId?: string | null;
  description: string;
  quantity: number;
  unitAmount: number;
  discountAmount: number;
  lineTotal: number;
  periodStart?: string | null;
  periodEnd?: string | null;
}

export interface AdjustmentDto {
  id: string;
  invoiceId: string;
  paymentId?: string | null;
  adjustmentType: AdjustmentType;
  amount: number;
  reason: string;
  referenceNumber?: string | null;
  createdByUserId?: string | null;
  createdAt: string;
}

export interface InvoiceDto {
  id: string;
  studentId: string;
  studentName: string;
  admissionNumber: string;
  invoiceNumber: string;
  billingMonth: string;
  custom: boolean;
  issueDate: string;
  dueDate: string;
  originalDueDate: string;
  adjustedForHoliday: boolean;
  currencyCode: string;
  subtotalAmount: number;
  discountAmount: number;
  lateFeeAmount: number;
  waivedAmount: number;
  totalAmount: number;
  paidAmount: number;
  refundedAmount: number;
  balanceAmount: number;
  status: InvoiceStatus;
  reminderStage: ReminderStage;
  lastRemindedAt?: string | null;
  notes?: string | null;
  version: number;
  items: InvoiceItemDto[];
  adjustments: AdjustmentDto[];
  remindersPaused?: boolean;
  reminderCount?: number;
  reminderPauseReason?: string | null;
}

export interface MonthlyBillingRunSummary {
  billingMonth: string;
  eligibleStudentsEvaluated: number;
  invoicesCreated: number;
  skippedAlreadyBilled: number;
  skippedNoApplicableFee: number;
  totalAmountBilled: number;
  createdInvoices: InvoiceDto[];
}

export interface PaymentAllocationDto {
  id: string;
  invoiceId: string;
  invoiceNumber: string;
  allocatedAmount: number;
  active: boolean;
}

export interface PaymentDto {
  id: string;
  studentId: string;
  studentName: string;
  receiptNumber: string;
  paymentMethod: PaymentMethod;
  referenceNumber?: string | null;
  amount: number;
  allocatedAmount: number;
  unallocatedAmount: number;
  currencyCode: string;
  paymentDate: string;
  receivedByUserId?: string | null;
  receivedByName: string;
  verificationStatus: VerificationStatus;
  verifiedByUserId?: string | null;
  verifiedAt?: string | null;
  verificationNotes?: string | null;
  notes?: string | null;
  createdAt: string;
  allocations: PaymentAllocationDto[];
}

export interface LedgerReconciliationDto {
  currencyCode: string;
  totalInvoices: number;
  openInvoicesCount: number;
  overdueInvoicesCount: number;
  totalBilled: number;
  totalDiscounts: number;
  totalLateFees: number;
  totalWaived: number;
  totalVerifiedCollected: number;
  totalRefunded: number;
  netCollected: number;
  totalOutstanding: number;
  pendingVerificationAmount: number;
  overdueAmount: number;
  reconciled: boolean;
}

export interface FeeReminderDto {
  id: string;
  invoiceId: string;
  invoiceNumber: string;
  studentId: string;
  studentName: string;
  guardianId?: string | null;
  notificationId?: string | null;
  reminderType: ReminderStage;
  scheduledDate: string;
  status: ReminderStatus;
  skipReason?: string | null;
  sentAt?: string | null;
}

export interface ReminderRunSummary {
  evaluatedDate: string;
  invoicesEvaluated: number;
  sentCount: number;
  skippedCount: number;
  reminders: FeeReminderDto[];
}

export interface BulkMarkPaidSummary {
  markedCount: number;
  skippedCount: number;
  totalCollected: number;
  createdPayments: PaymentDto[];
}

export function fetchFeeStructures(): Promise<FeeStructureDto[]> {
  return apiFetch<FeeStructureDto[]>('/api/v1/fees/structures');
}

export function createFeeStructure(payload: {
  batchId?: string | null;
  code: string;
  name: string;
  billingFrequency: BillingFrequency;
  amount: number;
  dueDayOfMonth: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  prorationPolicy: ProrationPolicy;
  lateFeeAmount: number;
  lateFeeGraceDays: number;
}): Promise<FeeStructureDto> {
  return apiFetch<FeeStructureDto>('/api/v1/fees/structures', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function updateFeeStructure(
  structureId: string,
  payload: { active?: boolean; amount?: number }
): Promise<FeeStructureDto> {
  return apiFetch<FeeStructureDto>(`/api/v1/fees/structures/${structureId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  });
}

export function fetchDiscounts(studentId?: string): Promise<StudentFeeDiscountDto[]> {
  const qs = studentId ? `?studentId=${encodeURIComponent(studentId)}` : '';
  return apiFetch<StudentFeeDiscountDto[]>(`/api/v1/fees/discounts${qs}`);
}

export function createDiscount(payload: {
  studentId: string;
  batchId?: string | null;
  discountType: DiscountType;
  discountValue: number;
  reason: string;
  effectiveFrom: string;
}): Promise<StudentFeeDiscountDto> {
  return apiFetch<StudentFeeDiscountDto>('/api/v1/fees/discounts', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function generateMonthlyInvoices(payload: {
  billingMonth: string;
  issueDate?: string;
}): Promise<MonthlyBillingRunSummary> {
  return apiFetch<MonthlyBillingRunSummary>('/api/v1/fees/invoices/generate-monthly', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchInvoices(params: {
  status?: InvoiceStatus | '';
  studentId?: string;
  billingMonth?: string;
  query?: string;
  page?: number;
  size?: number;
}): Promise<PageResponse<InvoiceDto>> {
  const qs = new URLSearchParams();
  if (params.status) qs.set('status', params.status);
  if (params.studentId) qs.set('studentId', params.studentId);
  if (params.billingMonth?.trim()) qs.set('billingMonth', params.billingMonth.trim());
  if (params.query?.trim()) qs.set('query', params.query.trim());
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiFetch<PageResponse<InvoiceDto>>(`/api/v1/fees/invoices?${qs.toString()}`);
}

export function markInvoicesPaid(payload: {
  invoiceIds: string[];
  paymentMethod?: PaymentMethod;
  paymentDate?: string;
  notes?: string;
  sendWhatsAppReceipt?: boolean;
}): Promise<BulkMarkPaidSummary> {
  return apiFetch<BulkMarkPaidSummary>('/api/v1/fees/invoices/mark-paid', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function applyLateFees(asOfDate?: string): Promise<{ updatedInvoices: number }> {
  const qs = asOfDate ? `?asOfDate=${encodeURIComponent(asOfDate)}` : '';
  return apiFetch<{ updatedInvoices: number }>(`/api/v1/fees/invoices/apply-late-fees${qs}`, {
    method: 'POST',
  });
}

export function fetchPayments(params: {
  verificationStatus?: VerificationStatus | '';
  studentId?: string;
  page?: number;
  size?: number;
}): Promise<PageResponse<PaymentDto>> {
  const qs = new URLSearchParams();
  if (params.verificationStatus) qs.set('verificationStatus', params.verificationStatus);
  if (params.studentId) qs.set('studentId', params.studentId);
  qs.set('page', String(params.page ?? 0));
  qs.set('size', String(params.size ?? 20));
  return apiFetch<PageResponse<PaymentDto>>(`/api/v1/fees/payments?${qs.toString()}`);
}

export function recordPayment(
  payload: {
    studentId: string;
    amount: number;
    paymentMethod: PaymentMethod;
    referenceNumber?: string;
    paymentDate?: string;
    receivedByName?: string;
    pendingVerification?: boolean;
    notes?: string;
    allocations?: Array<{ invoiceId: string; amount: number }>;
    sendWhatsAppReceipt?: boolean;
  },
  idempotencyKey?: string
): Promise<PaymentDto> {
  const headers: Record<string, string> = {};
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey;
  }
  return apiFetch<PaymentDto>('/api/v1/fees/payments', {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
  });
}

export function verifyPayment(
  paymentId: string,
  approve: boolean,
  notes?: string
): Promise<PaymentDto> {
  return apiFetch<PaymentDto>(`/api/v1/fees/payments/${paymentId}/verify`, {
    method: 'POST',
    body: JSON.stringify({ approve, notes }),
  });
}

export function applyAdjustment(payload: {
  invoiceId: string;
  paymentId?: string | null;
  adjustmentType: AdjustmentType;
  amount: number;
  reason: string;
  referenceNumber?: string;
}): Promise<AdjustmentDto> {
  return apiFetch<AdjustmentDto>('/api/v1/fees/adjustments', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchLedgerReconciliation(): Promise<LedgerReconciliationDto> {
  return apiFetch<LedgerReconciliationDto>('/api/v1/fees/reconciliation');
}

export function fetchFeeReminders(): Promise<FeeReminderDto[]> {
  return apiFetch<FeeReminderDto[]>('/api/v1/fees/reminders');
}

export interface FeeReminderConfigDto {
  remindersEnabled: boolean;
  upcomingDaysBefore: number;
  overdueRepeatDays: number;
  maxRemindersPerInvoice: number;
  quietHoursStart: string;
  quietHoursEnd: string;
}

export function runFeeReminders(asOfDate?: string): Promise<ReminderRunSummary> {
  const qs = asOfDate ? `?asOfDate=${encodeURIComponent(asOfDate)}` : '';
  return apiFetch<ReminderRunSummary>(`/api/v1/fees/reminders/run${qs}`, {
    method: 'POST',
  });
}

export function fetchFeeReminderConfig(): Promise<FeeReminderConfigDto> {
  return apiFetch<FeeReminderConfigDto>('/api/v1/fees/reminders/config');
}

export function updateFeeReminderConfig(payload: FeeReminderConfigDto): Promise<FeeReminderConfigDto> {
  return apiFetch<FeeReminderConfigDto>('/api/v1/fees/reminders/config', {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function pauseInvoiceReminders(
  invoiceId: string,
  paused: boolean,
  reason?: string
): Promise<InvoiceDto> {
  return apiFetch<InvoiceDto>(`/api/v1/fees/invoices/${encodeURIComponent(invoiceId)}/pause-reminders`, {
    method: 'POST',
    body: JSON.stringify({ paused, reason }),
  });
}

export function extendInvoiceDueDate(
  invoiceId: string,
  newDueDate: string,
  reason?: string
): Promise<InvoiceDto> {
  return apiFetch<InvoiceDto>(`/api/v1/fees/invoices/${encodeURIComponent(invoiceId)}/extend-due-date`, {
    method: 'POST',
    body: JSON.stringify({ newDueDate, reason }),
  });
}
