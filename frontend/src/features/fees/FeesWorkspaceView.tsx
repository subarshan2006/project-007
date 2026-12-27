import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  Bell,
  CalendarDays,
  CheckCircle2,
  Plus,
  Receipt,
  RefreshCw,
  ShieldCheck,
  Wallet,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { type BadgeTone, StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type AdjustmentType,
  type DiscountType,
  type FeeReminderConfigDto,
  type FeeReminderDto,
  type FeeStructureDto,
  type InvoiceDto,
  type InvoiceStatus,
  type LedgerReconciliationDto,
  type PaymentDto,
  type PaymentMethod,
  type ProrationPolicy,
  type StudentFeeDiscountDto,
  type VerificationStatus,
  applyAdjustment,
  applyLateFees,
  createDiscount,
  createFeeStructure,
  extendInvoiceDueDate,
  fetchDiscounts,
  fetchFeeReminderConfig,
  fetchFeeReminders,
  fetchFeeStructures,
  fetchInvoices,
  fetchLedgerReconciliation,
  fetchPayments,
  generateMonthlyInvoices,
  markInvoicesPaid,
  pauseInvoiceReminders,
  recordPayment,
  runFeeReminders,
  updateFeeReminderConfig,
  updateFeeStructure,
  verifyPayment,
} from './feesApi';

type FeesTab = 'invoices' | 'payments' | 'setup';

const INVOICE_STATUS_TONE: Record<InvoiceStatus, BadgeTone> = {
  DRAFT: 'neutral',
  ISSUED: 'finalized',
  PARTIALLY_PAID: 'late',
  PAID: 'present',
  OVERDUE: 'absent',
  WAIVED: 'leave',
  VOID: 'neutral',
};

const VERIFICATION_TONE: Record<VerificationStatus, BadgeTone> = {
  PENDING_VERIFICATION: 'late',
  VERIFIED: 'present',
  REJECTED: 'absent',
};

export function FeesWorkspaceView() {
  const { centre, hasPermission } = useAuth();
  const canManageFees = hasPermission('FEES_MANAGE');
  const canRecordPayment = hasPermission('PAYMENT_RECORD');
  const canAdjustPayment = hasPermission('PAYMENT_ADJUST');
  const canViewAll = hasPermission('FEES_VIEW_ALL') || canManageFees;

  const [tab, setTab] = useState<FeesTab>('invoices');
  const [billingMonth, setBillingMonth] = useState(() => new Date().toISOString().slice(0, 7));
  const [statusFilter, setStatusFilter] = useState<InvoiceStatus | ''>('');
  const [invoiceQuery, setInvoiceQuery] = useState('');
  const [invoiceMonthFilter, setInvoiceMonthFilter] = useState('');
  const [selectedInvoiceIds, setSelectedInvoiceIds] = useState<string[]>([]);
  const [bulkPayMethod, setBulkPayMethod] = useState<PaymentMethod>('CASH');
  const [bulkSendWhatsApp, setBulkSendWhatsApp] = useState(true);

  const [reconciliation, setReconciliation] = useState<LedgerReconciliationDto | null>(null);
  const [invoices, setInvoices] = useState<InvoiceDto[]>([]);
  const [payments, setPayments] = useState<PaymentDto[]>([]);
  const [structures, setStructures] = useState<FeeStructureDto[]>([]);
  const [discounts, setDiscounts] = useState<StudentFeeDiscountDto[]>([]);
  const [reminders, setReminders] = useState<FeeReminderDto[]>([]);
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [students, setStudents] = useState<StudentDto[]>([]);

  const [loading, setLoading] = useState(true);
  const [working, setWorking] = useState(false);
  const [feedback, setFeedback] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Payment Drawer Modal
  const [paymentTargetInvoice, setPaymentTargetInvoice] = useState<InvoiceDto | null>(null);
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState<PaymentMethod>('UPI');
  const [payRef, setPayRef] = useState('');
  const [payPendingVerify, setPayPendingVerify] = useState(false);
  const [paySendWhatsAppReceipt, setPaySendWhatsAppReceipt] = useState(true);

  // Adjustment Modal
  const [adjustTargetInvoice, setAdjustTargetInvoice] = useState<InvoiceDto | null>(null);
  const [adjType, setAdjType] = useState<AdjustmentType>('WAIVER');
  const [adjAmount, setAdjAmount] = useState('');
  const [adjReason, setAdjReason] = useState('');
  const [adjPaymentId, setAdjPaymentId] = useState('');

  // Schedule Rules & Due Extension Modals
  const [scheduleConfigOpen, setScheduleConfigOpen] = useState(false);
  const [reminderConfig, setReminderConfig] = useState<FeeReminderConfigDto>({
    remindersEnabled: true,
    upcomingDaysBefore: 2,
    overdueRepeatDays: 2,
    maxRemindersPerInvoice: 6,
    quietHoursStart: '21:00',
    quietHoursEnd: '08:00',
  });
  const [extendTargetInvoice, setExtendTargetInvoice] = useState<InvoiceDto | null>(null);
  const [extendDueDate, setExtendDueDate] = useState('');
  const [extendReason, setExtendReason] = useState('');

  // Fee Structure Create Form
  const [strBatchId, setStrBatchId] = useState('');
  const [strCode, setStrCode] = useState('');
  const [strName, setStrName] = useState('');
  const [strAmount, setStrAmount] = useState('');
  const [strDueDay, setStrDueDay] = useState('10');
  const [strEffectiveFrom, setStrEffectiveFrom] = useState(() => new Date().toISOString().slice(0, 10));
  const [strProration, setStrProration] = useState<ProrationPolicy>('PRO_RATA_DAILY');
  const [strLateFee, setStrLateFee] = useState('0.00');

  // Discount Create Form
  const [discStudentId, setDiscStudentId] = useState('');
  const [discType, setDiscType] = useState<DiscountType>('PERCENTAGE');
  const [discValue, setDiscValue] = useState('10');
  const [discReason, setDiscReason] = useState('');

  const loadWorkspace = useCallback(async () => {
    setLoading(true);
    try {
      const [invPage, payPage] = await Promise.all([
        fetchInvoices({
          status: statusFilter,
          billingMonth: invoiceMonthFilter,
          query: invoiceQuery,
          page: 0,
          size: 50,
        }),
        fetchPayments({ page: 0, size: 25 }),
      ]);
      setInvoices(invPage.items);
      setSelectedInvoiceIds((prev) =>
        prev.filter((id) => invPage.items.some((inv) => inv.id === id && inv.balanceAmount > 0 && inv.status !== 'VOID'))
      );
      setPayments(payPage.items);

      if (canViewAll) {
        const [recRes, strRes, discRes, remRes, batchRes, stuRes] = await Promise.all([
          fetchLedgerReconciliation(),
          fetchFeeStructures(),
          fetchDiscounts(),
          fetchFeeReminders(),
          fetchBatches({ page: 0, size: 50 }),
          fetchStudents({ page: 0, size: 50 }),
        ]);
        setReconciliation(recRes);
        setStructures(strRes);
        setDiscounts(discRes);
        setReminders(remRes);
        setBatches(batchRes.items);
        setStudents(stuRes.items);
      }
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load fees workspace.',
      });
    } finally {
      setLoading(false);
    }
  }, [canViewAll, statusFilter, invoiceMonthFilter, invoiceQuery]);

  useEffect(() => {
    void loadWorkspace();
  }, [loadWorkspace]);

  const handleGenerateMonthly = async () => {
    setWorking(true);
    setFeedback(null);
    try {
      const summary = await generateMonthlyInvoices({ billingMonth });
      setFeedback({
        tone: 'present',
        text: `Billing ${summary.billingMonth}: created ${summary.invoicesCreated} invoice(s) totaling ${centre?.currencyCode ?? 'INR'} ${summary.totalAmountBilled.toFixed(2)} (${summary.skippedAlreadyBilled} already billed).`,
      });
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Monthly invoice generation failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleApplyLateFees = async () => {
    setWorking(true);
    setFeedback(null);
    try {
      const res = await applyLateFees();
      setFeedback({
        tone: 'present',
        text: `Refreshed overdue statuses across ${res.updatedInvoices} invoice(s).`,
      });
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Late fee update failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleRecordPaymentSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!paymentTargetInvoice) return;
    setWorking(true);
    setFeedback(null);
    try {
      const amt = Number.parseFloat(payAmount);
      const created = await recordPayment(
        {
          studentId: paymentTargetInvoice.studentId,
          amount: amt,
          paymentMethod: payMethod,
          referenceNumber: payRef || undefined,
          pendingVerification: payPendingVerify,
          allocations: [{ invoiceId: paymentTargetInvoice.id, amount: amt }],
          sendWhatsAppReceipt: !payPendingVerify && paySendWhatsAppReceipt,
        },
        `ui-pay-${paymentTargetInvoice.id}-${amt}-${payRef || 'cash'}`
      );
      setFeedback({
        tone: 'present',
        text: `Payment entry ${created.receiptNumber} recorded (${created.verificationStatus})${
          !payPendingVerify && paySendWhatsAppReceipt ? ' — WhatsApp payment confirmation queued.' : '.'
        }`,
      });
      setPaymentTargetInvoice(null);
      setPayAmount('');
      setPayRef('');
      setPayPendingVerify(false);
      setPaySendWhatsAppReceipt(true);
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Payment recording failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleVerifyPayment = async (paymentId: string, approve: boolean) => {
    setWorking(true);
    setFeedback(null);
    try {
      const updated = await verifyPayment(
        paymentId,
        approve,
        approve ? 'Verified in Admin ledger' : 'Rejected after bank check'
      );
      setFeedback({
        tone: 'present',
        text: `Payment entry ${updated.receiptNumber} marked ${updated.verificationStatus}.`,
      });
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Payment verification update failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleAdjustmentSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!adjustTargetInvoice) return;
    setWorking(true);
    setFeedback(null);
    try {
      const created = await applyAdjustment({
        invoiceId: adjustTargetInvoice.id,
        paymentId: adjPaymentId || null,
        adjustmentType: adjType,
        amount: Number.parseFloat(adjAmount),
        reason: adjReason,
      });
      setFeedback({
        tone: 'present',
        text: `Recorded ${created.adjustmentType} of ${adjustTargetInvoice.currencyCode} ${created.amount.toFixed(2)}.`,
      });
      setAdjustTargetInvoice(null);
      setAdjAmount('');
      setAdjReason('');
      setAdjPaymentId('');
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Fee adjustment failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleCreateStructure = async (e: React.FormEvent) => {
    e.preventDefault();
    setWorking(true);
    setFeedback(null);
    try {
      const created = await createFeeStructure({
        batchId: strBatchId || null,
        code: strCode,
        name: strName,
        billingFrequency: 'MONTHLY',
        amount: Number.parseFloat(strAmount),
        dueDayOfMonth: Number.parseInt(strDueDay, 10) || 10,
        effectiveFrom: strEffectiveFrom,
        prorationPolicy: strProration,
        lateFeeAmount: Number.parseFloat(strLateFee) || 0,
        lateFeeGraceDays: 5,
      });
      setFeedback({ tone: 'present', text: `Fee structure ${created.code} created.` });
      setStrCode('');
      setStrName('');
      setStrAmount('');
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to save fee structure.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleCreateDiscount = async (e: React.FormEvent) => {
    e.preventDefault();
    setWorking(true);
    setFeedback(null);
    try {
      await createDiscount({
        studentId: discStudentId,
        discountType: discType,
        discountValue: Number.parseFloat(discValue) || 0,
        reason: discReason,
        effectiveFrom: new Date().toISOString().slice(0, 10),
      });
      setFeedback({ tone: 'present', text: 'Student discount / exemption rule saved.' });
      setDiscReason('');
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to save discount.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleRunReminders = async () => {
    setWorking(true);
    setFeedback(null);
    try {
      const summary = await runFeeReminders();
      setFeedback({
        tone: 'present',
        text: `Fee reminders (${summary.evaluatedDate}): ${summary.sentCount} sent, ${summary.skippedCount} skipped.`,
      });
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Reminder evaluation failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const unpaidInvoices = invoices.filter((inv) => inv.balanceAmount > 0 && inv.status !== 'VOID');

  const toggleInvoiceSelection = (invoiceId: string) => {
    setSelectedInvoiceIds((prev) =>
      prev.includes(invoiceId) ? prev.filter((id) => id !== invoiceId) : [...prev, invoiceId]
    );
  };

  const toggleSelectAllUnpaid = () => {
    if (selectedInvoiceIds.length === unpaidInvoices.length && unpaidInvoices.length > 0) {
      setSelectedInvoiceIds([]);
    } else {
      setSelectedInvoiceIds(unpaidInvoices.map((inv) => inv.id));
    }
  };

  const handleBulkMarkPaid = async () => {
    if (selectedInvoiceIds.length === 0) return;
    setWorking(true);
    setFeedback(null);
    try {
      const res = await markInvoicesPaid({
        invoiceIds: selectedInvoiceIds,
        paymentMethod: bulkPayMethod,
        sendWhatsAppReceipt: bulkSendWhatsApp,
      });
      setSelectedInvoiceIds([]);
      setFeedback({
        tone: 'present',
        text: `Marked ${res.markedCount} invoice(s) as PAID (${currency} ${res.totalCollected.toFixed(2)} collected)${
          bulkSendWhatsApp ? ' — WhatsApp payment confirmations queued in parent language.' : '.'
        }`,
      });
      await loadWorkspace();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to mark selected fees as paid.',
      });
    } finally {
      setWorking(false);
    }
  };

  const currency = reconciliation?.currencyCode ?? centre?.currencyCode ?? 'INR';

  return (
    <div className="space-y-6">
      {/* Header & Billing Action Bar */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">
            Fees, Invoices & Payment Ledger
          </h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Decimal billing, pro-rata mid-month rules, offline receipts, append-only refunds/waivers, and due reminders.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {canManageFees && (
            <>
              <input
                aria-label="Billing Month"
                type="month"
                value={billingMonth}
                onChange={(e) => setBillingMonth(e.target.value)}
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 font-mono text-xs"
              />
              <button
                type="button"
                disabled={working}
                onClick={handleGenerateMonthly}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-60"
              >
                <CalendarDays className="h-3.5 w-3.5" aria-hidden="true" />
                Generate Monthly Invoices
              </button>
              <button
                type="button"
                disabled={working}
                onClick={handleApplyLateFees}
                className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)] disabled:opacity-60"
              >
                Apply Overdue Late Fees
              </button>
              <button
                type="button"
                onClick={() => {
                  void fetchFeeReminderConfig()
                    .then(setReminderConfig)
                    .catch(() => {});
                  setScheduleConfigOpen(true);
                }}
                className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)]"
              >
                <Bell className="h-3.5 w-3.5" aria-hidden="true" />
                Reminder Schedule Rules
              </button>
            </>
          )}
          <button
            type="button"
            onClick={() => void loadWorkspace()}
            className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-medium text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)]"
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            Refresh
          </button>
        </div>
      </div>

      {feedback && (
        <div
          role="alert"
          className={`flex items-start gap-2 rounded-lg border p-3 text-sm ${
            feedback.tone === 'present'
              ? 'border-[#86EFAC] bg-[#DCFCE7] text-[#166534]'
              : 'border-[#FCA5A5] bg-[#FEE2E2] text-[#991B1B]'
          }`}
        >
          {feedback.tone === 'present' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          ) : (
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          )}
          <span>{feedback.text}</span>
        </div>
      )}

      {/* Reconciliation Summary Cards */}
      {reconciliation && (
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
            <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Total Billed</div>
            <div className="mt-1 font-mono text-lg font-bold text-[var(--tf-navy-900)]">
              {currency} {reconciliation.totalBilled.toFixed(2)}
            </div>
            <div className="text-[11px] text-[var(--tf-text-muted)]">
              {reconciliation.totalInvoices} active invoice(s)
            </div>
          </div>
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
            <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Net Collected</div>
            <div className="mt-1 font-mono text-lg font-bold text-[#166534]">
              {currency} {reconciliation.netCollected.toFixed(2)}
            </div>
            <div className="text-[11px] text-[var(--tf-text-muted)]">
              Refunded: {currency} {reconciliation.totalRefunded.toFixed(2)}
            </div>
          </div>
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
            <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Outstanding</div>
            <div className="mt-1 font-mono text-lg font-bold text-[var(--tf-navy-900)]">
              {currency} {reconciliation.totalOutstanding.toFixed(2)}
            </div>
            <div className="text-[11px] text-[var(--tf-text-muted)]">
              {reconciliation.openInvoicesCount} open invoice(s)
            </div>
          </div>
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
            <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Overdue Balance</div>
            <div className="mt-1 font-mono text-lg font-bold text-[#991B1B]">
              {currency} {reconciliation.overdueAmount.toFixed(2)}
            </div>
            <div className="text-[11px] text-[var(--tf-text-muted)]">
              {reconciliation.overdueInvoicesCount} overdue
            </div>
          </div>
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
            <div className="flex items-center justify-between text-xs font-semibold text-[var(--tf-text-secondary)]">
              <span>Reconciliation</span>
              <ShieldCheck className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            </div>
            <div className="mt-2">
              <StatusBadge tone={reconciliation.reconciled ? 'present' : 'absent'}>
                {reconciliation.reconciled ? 'RECONCILED' : 'MISMATCH'}
              </StatusBadge>
            </div>
            <div className="mt-1 text-[11px] text-[var(--tf-text-muted)]">
              Pending verify: {currency} {reconciliation.pendingVerificationAmount.toFixed(2)}
            </div>
          </div>
        </div>
      )}

      {/* Navigation Tabs */}
      <div className="flex flex-wrap gap-2 border-b border-[var(--tf-border-subtle)] pb-2">
        {(
          [
            { id: 'invoices', label: `Invoices (${invoices.length})` },
            { id: 'payments', label: `Payments & Receipts (${payments.length})` },
            ...(canViewAll ? [{ id: 'setup', label: 'Fee Structures, Discounts & Reminders' }] : []),
          ] as Array<{ id: FeesTab; label: string }>
        ).map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => setTab(item.id)}
            className={`rounded-lg px-3.5 py-1.5 text-xs font-semibold transition ${
              tab === item.id
                ? 'bg-[var(--tf-navy-800)] text-white'
                : 'bg-white text-[var(--tf-text-secondary)] border border-[var(--tf-border-input)] hover:bg-[var(--tf-bg-subtle)]'
            }`}
          >
            {item.label}
          </button>
        ))}
      </div>

      {/* TAB 1: Invoices */}
      {tab === 'invoices' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Wallet className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
              Student Invoices
            </h2>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={invoiceQuery}
                onChange={(e) => setInvoiceQuery(e.target.value)}
                placeholder="Search student or Adm #…"
                aria-label="Search student invoices"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs"
              />
              <input
                type="month"
                value={invoiceMonthFilter}
                onChange={(e) => setInvoiceMonthFilter(e.target.value)}
                aria-label="Filter invoices by billing month"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 font-mono text-xs"
              />
              {invoiceMonthFilter && (
                <button
                  type="button"
                  onClick={() => setInvoiceMonthFilter('')}
                  className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2 py-1 text-xs text-[var(--tf-text-secondary)]"
                >
                  All Months
                </button>
              )}
              <div className="flex flex-wrap gap-1.5">
                {(['', 'ISSUED', 'PARTIALLY_PAID', 'OVERDUE', 'PAID', 'WAIVED'] as Array<InvoiceStatus | ''>).map(
                  (s) => (
                    <button
                      key={s || 'ALL'}
                      type="button"
                      onClick={() => setStatusFilter(s)}
                      className={`rounded-lg border px-2.5 py-1 text-xs font-semibold ${
                        statusFilter === s
                          ? 'bg-[var(--tf-navy-800)] text-white border-[var(--tf-navy-800)]'
                          : 'bg-white text-[var(--tf-text-secondary)] border-[var(--tf-border-input)]'
                      }`}
                    >
                      {s || 'All'}
                    </button>
                  )
                )}
              </div>
            </div>
          </div>

          {/* Fee Checkbox Selection & Quick Mark Paid Bar */}
          {canRecordPayment && unpaidInvoices.length > 0 && (
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-blue-200)] bg-[var(--tf-blue-50)] px-3.5 py-2.5 text-xs">
              <label className="inline-flex items-center gap-2 font-semibold text-[var(--tf-navy-900)] cursor-pointer">
                <input
                  type="checkbox"
                  checked={selectedInvoiceIds.length === unpaidInvoices.length && unpaidInvoices.length > 0}
                  onChange={toggleSelectAllUnpaid}
                  aria-label="Select all unpaid invoices"
                />
                Select all unpaid ({unpaidInvoices.length})
              </label>

              <div className="flex flex-wrap items-center gap-2.5">
                <select
                  aria-label="Quick mark paid payment method"
                  value={bulkPayMethod}
                  onChange={(e) => setBulkPayMethod(e.target.value as PaymentMethod)}
                  className="rounded-md border border-[var(--tf-border-input)] bg-white px-2 py-1 text-xs font-medium"
                >
                  <option value="CASH">Cash</option>
                  <option value="UPI">UPI</option>
                  <option value="BANK_TRANSFER">Bank Transfer</option>
                  <option value="CARD">Card</option>
                </select>
                <label className="inline-flex items-center gap-1.5 text-xs font-medium text-[var(--tf-navy-800)]">
                  <input
                    type="checkbox"
                    checked={bulkSendWhatsApp}
                    onChange={(e) => setBulkSendWhatsApp(e.target.checked)}
                  />
                  Send WhatsApp Confirmation
                </label>
                <button
                  type="button"
                  disabled={working || selectedInvoiceIds.length === 0}
                  onClick={() => void handleBulkMarkPaid()}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[#166534] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[#14532D] disabled:opacity-50"
                >
                  <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                  Mark Paid ({selectedInvoiceIds.length})
                </button>
              </div>
            </div>
          )}

          {loading && invoices.length === 0 ? (
            <div className="py-8 text-center text-sm text-[var(--tf-text-muted)]">Loading fee invoices…</div>
          ) : invoices.length > 0 ? (
            <div className="space-y-3">
              {invoices.map((inv) => {
                const isUnpaid = inv.balanceAmount > 0 && inv.status !== 'VOID';
                const isPaid = inv.status === 'PAID' || inv.status === 'WAIVED';
                const isChecked = isPaid || selectedInvoiceIds.includes(inv.id);
                return (
                <div
                  key={inv.id}
                  className={`rounded-lg border p-4 space-y-2.5 ${
                    selectedInvoiceIds.includes(inv.id)
                      ? 'border-[var(--tf-blue-600)] bg-[var(--tf-blue-50)]/50'
                      : 'border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)]'
                  }`}
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="flex items-start gap-3">
                      {canRecordPayment && (
                        <input
                          type="checkbox"
                          checked={isChecked}
                          disabled={!isUnpaid}
                          onChange={() => isUnpaid && toggleInvoiceSelection(inv.id)}
                          aria-label={
                            isPaid
                              ? `${inv.studentName} fee paid`
                              : `Select ${inv.studentName} invoice ${inv.invoiceNumber} to mark paid`
                          }
                          className="mt-1 h-4 w-4 rounded border-[var(--tf-border-input)] accent-[#166534] cursor-pointer disabled:cursor-default"
                        />
                      )}
                      <div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-mono text-xs font-bold text-[var(--tf-navy-900)]">
                            {inv.invoiceNumber}
                          </span>
                          <span className="text-sm font-semibold text-[var(--tf-text-primary)]">
                            {inv.studentName}
                          </span>
                          <span className="font-mono text-xs text-[var(--tf-text-muted)]">
                            {inv.billingMonth}
                          </span>
                          {inv.adjustedForHoliday && (
                            <StatusBadge tone="leave">Holiday Due Shifted</StatusBadge>
                          )}
                        </div>
                        <div className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                          Due: <span className="font-mono font-semibold">{inv.dueDate}</span> • Total:{' '}
                          <span className="font-mono font-semibold">
                            {inv.currencyCode} {inv.totalAmount.toFixed(2)}
                          </span>{' '}
                          • Paid:{' '}
                          <span className="font-mono">
                            {inv.currencyCode} {(inv.paidAmount - inv.refundedAmount).toFixed(2)}
                          </span>{' '}
                          • Balance:{' '}
                          <span className="font-mono font-bold text-[var(--tf-navy-900)]">
                            {inv.currencyCode} {inv.balanceAmount.toFixed(2)}
                          </span>
                        </div>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      <StatusBadge tone={INVOICE_STATUS_TONE[inv.status]}>{inv.status}</StatusBadge>
                      {inv.remindersPaused && (
                        <StatusBadge tone="late">Reminders Paused</StatusBadge>
                      )}
                      {canRecordPayment && inv.balanceAmount > 0 && inv.status !== 'VOID' && (
                        <button
                          type="button"
                          onClick={() => {
                            setPaymentTargetInvoice(inv);
                            setPayAmount(inv.balanceAmount.toFixed(2));
                          }}
                          className="rounded-lg bg-[var(--tf-mode-primary)] px-2.5 py-1 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)]"
                        >
                          Record Payment
                        </button>
                      )}
                      {canManageFees && inv.balanceAmount > 0 && inv.status !== 'VOID' && (
                        <>
                          <button
                            type="button"
                            disabled={working}
                            onClick={() => {
                              setWorking(true);
                              void pauseInvoiceReminders(inv.id, !inv.remindersPaused, inv.remindersPaused ? '' : 'Paused by Admin')
                                .then(() => loadWorkspace())
                                .finally(() => setWorking(false));
                            }}
                            className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-slate-50"
                          >
                            {inv.remindersPaused ? 'Resume Reminders' : 'Pause Reminders'}
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              setExtendTargetInvoice(inv);
                              setExtendDueDate(inv.dueDate);
                              setExtendReason('');
                            }}
                            className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-slate-50"
                          >
                            Extend Due Date
                          </button>
                        </>
                      )}
                      {canAdjustPayment && inv.status !== 'VOID' && (
                        <button
                          type="button"
                          onClick={() => {
                            setAdjustTargetInvoice(inv);
                            setAdjType('WAIVER');
                            setAdjAmount(inv.balanceAmount > 0 ? inv.balanceAmount.toFixed(2) : '0.00');
                          }}
                          className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-slate-50"
                        >
                          Adjust / Refund
                        </button>
                      )}
                    </div>
                  </div>

                  {inv.items.length > 0 && (
                    <ul className="space-y-0.5 text-xs text-[var(--tf-text-secondary)] border-t border-[var(--tf-border-subtle)] pt-2">
                      {inv.items.map((item) => (
                        <li key={item.id} className="flex justify-between gap-2">
                          <span>{item.description}</span>
                          <span className="font-mono">
                            {inv.currencyCode} {item.lineTotal.toFixed(2)}
                          </span>
                        </li>
                      ))}
                    </ul>
                  )}

                  {inv.adjustments.length > 0 && (
                    <div className="text-[11px] text-[#92400E] bg-[#FFFBEB] rounded px-2.5 py-1.5 border border-[#FDE68A]">
                      Adjustments:{' '}
                      {inv.adjustments
                        .map(
                          (a) =>
                            `${a.adjustmentType} ${inv.currencyCode} ${a.amount.toFixed(2)} (${a.reason})`
                        )
                        .join(' | ')}
                    </div>
                  )}
                </div>
                );
              })}
            </div>
          ) : (
            <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-8 text-center text-sm text-[var(--tf-text-muted)]">
              No invoices recorded yet. Configure a monthly fee structure and click Generate Monthly Invoices.
            </div>
          )}
        </section>
      )}

      {/* TAB 2: Manual Payments Ledger */}
      {tab === 'payments' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <Receipt className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            Manual Payment Status Ledger
          </h2>
          {payments.length > 0 ? (
            <div className="space-y-3">
              {payments.map((p) => (
                <div
                  key={p.id}
                  className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4"
                >
                  <div className="space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs font-bold text-[var(--tf-navy-900)]">
                        {p.receiptNumber}
                      </span>
                      <span className="text-sm font-semibold text-[var(--tf-text-primary)]">
                        {p.studentName}
                      </span>
                      <StatusBadge tone="neutral">{p.paymentMethod}</StatusBadge>
                      <StatusBadge tone={VERIFICATION_TONE[p.verificationStatus]}>
                        {p.verificationStatus}
                      </StatusBadge>
                    </div>
                    <div className="text-xs text-[var(--tf-text-secondary)]">
                      Amount:{' '}
                      <span className="font-mono font-bold text-[var(--tf-navy-900)]">
                        {p.currencyCode} {p.amount.toFixed(2)}
                      </span>{' '}
                      • Received by: {p.receivedByName} • Date: <span className="font-mono">{p.paymentDate}</span>
                      {p.referenceNumber ? ` • Ref: ${p.referenceNumber}` : ''}
                    </div>
                    {p.allocations.length > 0 && (
                      <div className="text-[11px] font-mono text-[var(--tf-text-muted)]">
                        Allocated:{' '}
                        {p.allocations
                          .map((a) => `${a.invoiceNumber} (${p.currencyCode} ${a.allocatedAmount.toFixed(2)})`)
                          .join(', ')}
                      </div>
                    )}
                  </div>

                  {p.verificationStatus === 'PENDING_VERIFICATION' && (canAdjustPayment || canManageFees) && (
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        disabled={working}
                        onClick={() => handleVerifyPayment(p.id, true)}
                        className="rounded-lg border border-[#16A34A] bg-white px-2.5 py-1 text-xs font-semibold text-[#15803D] hover:bg-[#DCFCE7]"
                      >
                        Verify Payment
                      </button>
                      <button
                        type="button"
                        disabled={working}
                        onClick={() => handleVerifyPayment(p.id, false)}
                        className="rounded-lg border border-[#FCA5A5] bg-white px-2.5 py-1 text-xs font-semibold text-[#991B1B] hover:bg-[#FEE2E2]"
                      >
                        Reject
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          ) : (
            <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-8 text-center text-sm text-[var(--tf-text-muted)]">
              No payment entries recorded yet.
            </div>
          )}
        </section>
      )}

      {/* TAB 3: Fee Structures, Discounts & Reminders */}
      {tab === 'setup' && canViewAll && (
        <div className="grid gap-6 lg:grid-cols-2">
          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
            <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
              Fee Structures ({structures.length})
            </h2>
            {canManageFees && (
              <form onSubmit={handleCreateStructure} className="grid gap-2.5 sm:grid-cols-2 rounded-lg bg-[var(--tf-bg-subtle)] p-3.5 border border-[var(--tf-border-subtle)]">
                <input
                  required
                  placeholder="Code (e.g. MATH_10)"
                  value={strCode}
                  onChange={(e) => setStrCode(e.target.value)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 font-mono text-xs"
                />
                <input
                  required
                  placeholder="Structure Name"
                  value={strName}
                  onChange={(e) => setStrName(e.target.value)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                />
                <select
                  aria-label="Target Batch"
                  value={strBatchId}
                  onChange={(e) => setStrBatchId(e.target.value)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                >
                  <option value="">Centre-Wide (All Active Students)</option>
                  {batches.map((b) => (
                    <option key={b.id} value={b.id}>
                      Batch: {b.name}
                    </option>
                  ))}
                </select>
                <input
                  required
                  type="number"
                  step="0.01"
                  min="0"
                  placeholder="Monthly Amount"
                  value={strAmount}
                  onChange={(e) => setStrAmount(e.target.value)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 font-mono text-xs"
                />
                <select
                  aria-label="Proration Policy"
                  value={strProration}
                  onChange={(e) => setStrProration(e.target.value as ProrationPolicy)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                >
                  <option value="PRO_RATA_DAILY">Prorate Mid-Month Join/Exit</option>
                  <option value="FULL_MONTH">Charge Full Month</option>
                </select>
                <div className="grid grid-cols-2 gap-1.5">
                  <input
                    type="number"
                    min="1"
                    max="28"
                    placeholder="Due day"
                    value={strDueDay}
                    onChange={(e) => setStrDueDay(e.target.value)}
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2 py-1.5 font-mono text-xs"
                  />
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    placeholder="Late fee"
                    value={strLateFee}
                    onChange={(e) => setStrLateFee(e.target.value)}
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2 py-1.5 font-mono text-xs"
                  />
                </div>
                <input
                  type="date"
                  required
                  value={strEffectiveFrom}
                  onChange={(e) => setStrEffectiveFrom(e.target.value)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 font-mono text-xs"
                />
                <button
                  type="submit"
                  disabled={working}
                  className="inline-flex items-center justify-center gap-1 rounded-lg bg-[var(--tf-mode-primary)] px-3 py-1.5 text-xs font-semibold text-white"
                >
                  <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                  Save Fee Rule
                </button>
              </form>
            )}
            <div className="space-y-2">
              {structures.map((fs) => (
                <div key={fs.id} className="flex items-center justify-between rounded-lg border border-[var(--tf-border-subtle)] p-3 text-xs">
                  <div>
                    <div className="font-semibold text-[var(--tf-navy-900)]">
                      <span className="font-mono">{fs.code}</span> • {fs.name}
                    </div>
                    <div className="text-[var(--tf-text-secondary)]">
                      {fs.batchName ? `Batch: ${fs.batchName}` : 'Centre-wide'} • {currency} {fs.amount.toFixed(2)} •{' '}
                      {fs.prorationPolicy} • Due day {fs.dueDayOfMonth}
                    </div>
                  </div>
                  {canManageFees && (
                    <button
                      type="button"
                      onClick={() => void updateFeeStructure(fs.id, { active: !fs.active }).then(loadWorkspace)}
                      className="rounded border border-[var(--tf-border-input)] px-2 py-1 text-[11px] font-semibold"
                    >
                      {fs.active ? 'Disable' : 'Enable'}
                    </button>
                  )}
                </div>
              ))}
            </div>
          </section>

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-5">
            <div className="space-y-3">
              <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                Student Discounts & Exemptions ({discounts.length})
              </h2>
              {canManageFees && students.length > 0 && (
                <form onSubmit={handleCreateDiscount} className="grid gap-2 sm:grid-cols-2 rounded-lg bg-[var(--tf-bg-subtle)] p-3 border border-[var(--tf-border-subtle)]">
                  <select
                    required
                    aria-label="Discount Student"
                    value={discStudentId}
                    onChange={(e) => setDiscStudentId(e.target.value)}
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2 py-1.5 text-xs"
                  >
                    <option value="">Select student…</option>
                    {students.map((st) => (
                      <option key={st.id} value={st.id}>
                        {st.fullName} ({st.admissionNumber})
                      </option>
                    ))}
                  </select>
                  <select
                    aria-label="Discount Type"
                    value={discType}
                    onChange={(e) => setDiscType(e.target.value as DiscountType)}
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2 py-1.5 text-xs"
                  >
                    <option value="PERCENTAGE">Percentage (%)</option>
                    <option value="FLAT">Flat Discount</option>
                    <option value="EXEMPTION">100% Exempt</option>
                  </select>
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    value={discValue}
                    disabled={discType === 'EXEMPTION'}
                    onChange={(e) => setDiscValue(e.target.value)}
                    placeholder="Value"
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 font-mono text-xs"
                  />
                  <input
                    required
                    placeholder="Reason"
                    value={discReason}
                    onChange={(e) => setDiscReason(e.target.value)}
                    className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                  />
                  <button
                    type="submit"
                    disabled={working}
                    className="sm:col-span-2 rounded-lg bg-[var(--tf-navy-800)] px-3 py-1.5 text-xs font-semibold text-white"
                  >
                    Assign Student Discount
                  </button>
                </form>
              )}
              <div className="space-y-1.5">
                {discounts.map((d) => (
                  <div key={d.id} className="flex justify-between rounded border border-[var(--tf-border-subtle)] px-3 py-2 text-xs">
                    <span>
                      <strong>{d.studentName}</strong> — {d.discountType}{' '}
                      {d.discountType === 'EXEMPTION' ? '100%' : d.discountValue} ({d.reason})
                    </span>
                    <StatusBadge tone={d.active ? 'present' : 'neutral'}>
                      {d.active ? 'ACTIVE' : 'INACTIVE'}
                    </StatusBadge>
                  </div>
                ))}
              </div>
            </div>

            <div className="border-t border-[var(--tf-border-subtle)] pt-4 space-y-3">
              <div className="flex items-center justify-between">
                <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
                  <Bell className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
                  Due & Overdue Reminders ({reminders.length})
                </h2>
                {canManageFees && (
                  <button
                    type="button"
                    disabled={working}
                    onClick={handleRunReminders}
                    className="rounded-lg bg-[var(--tf-mode-primary)] px-3 py-1.5 text-xs font-semibold text-white"
                  >
                    Send Due Reminders
                  </button>
                )}
              </div>
              <div className="space-y-1.5 max-h-48 overflow-y-auto">
                {reminders.map((r) => (
                  <div key={r.id} className="flex flex-wrap items-center justify-between gap-2 rounded border border-[var(--tf-border-subtle)] px-3 py-2 text-xs">
                    <span>
                      <strong className="font-mono">{r.invoiceNumber}</strong> • {r.studentName} • {r.reminderType}
                    </span>
                    <StatusBadge tone={r.status === 'SENT' ? 'present' : 'neutral'}>
                      {r.status}
                    </StatusBadge>
                  </div>
                ))}
              </div>
            </div>
          </section>
        </div>
      )}

      {/* Record Payment Modal */}
      {paymentTargetInvoice && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4">
          <form
            onSubmit={handleRecordPaymentSubmit}
            className="w-full max-w-md rounded-xl bg-white p-6 shadow-xl space-y-4"
          >
            <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
              Record Payment — {paymentTargetInvoice.invoiceNumber}
            </h2>
            <p className="text-xs text-[var(--tf-text-secondary)]">
              {paymentTargetInvoice.studentName} • Remaining balance:{' '}
              <span className="font-mono font-semibold">
                {paymentTargetInvoice.currencyCode} {paymentTargetInvoice.balanceAmount.toFixed(2)}
              </span>
            </p>
            <div>
              <label htmlFor="pay-amount" className="block text-xs font-semibold">
                Payment Amount
              </label>
              <input
                id="pay-amount"
                type="number"
                step="0.01"
                min="0.01"
                required
                value={payAmount}
                onChange={(e) => setPayAmount(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
              />
            </div>
            <div>
              <label htmlFor="pay-method" className="block text-xs font-semibold">
                Payment Method
              </label>
              <select
                id="pay-method"
                value={payMethod}
                onChange={(e) => setPayMethod(e.target.value as PaymentMethod)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="UPI">UPI</option>
                <option value="CASH">Cash</option>
                <option value="BANK_TRANSFER">Bank Transfer</option>
                <option value="CHEQUE">Cheque</option>
                <option value="CARD">Card</option>
              </select>
            </div>
            <div>
              <label htmlFor="pay-ref" className="block text-xs font-semibold">
                Reference / UTR / Cheque No.
              </label>
              <input
                id="pay-ref"
                type="text"
                value={payRef}
                onChange={(e) => setPayRef(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
              />
            </div>
            <label className="flex items-center gap-2 text-xs font-medium text-[var(--tf-text-primary)]">
              <input
                type="checkbox"
                checked={payPendingVerify}
                onChange={(e) => setPayPendingVerify(e.target.checked)}
              />
              Mark as Pending Verification (cheque/bank settlement pending)
            </label>
            <label className="flex items-center gap-2 text-xs font-medium text-[var(--tf-text-primary)]">
              <input
                type="checkbox"
                disabled={payPendingVerify}
                checked={!payPendingVerify && paySendWhatsAppReceipt}
                onChange={(e) => setPaySendWhatsAppReceipt(e.target.checked)}
              />
              Send WhatsApp payment confirmation to guardian
            </label>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setPaymentTargetInvoice(null)}
                className="rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={working}
                className="rounded-lg bg-[var(--tf-mode-primary)] px-4 py-1.5 text-xs font-semibold text-white"
              >
                Save Payment Entry
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Adjust / Waiver / Refund Modal */}
      {adjustTargetInvoice && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4">
          <form
            onSubmit={handleAdjustmentSubmit}
            className="w-full max-w-md rounded-xl bg-white p-6 shadow-xl space-y-4"
          >
            <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
              Ledger Adjustment — {adjustTargetInvoice.invoiceNumber}
            </h2>
            <div>
              <label htmlFor="adj-type" className="block text-xs font-semibold">
                Adjustment Type
              </label>
              <select
                id="adj-type"
                value={adjType}
                onChange={(e) => setAdjType(e.target.value as AdjustmentType)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="WAIVER">Fee Waiver</option>
                <option value="REFUND">Refund Payment</option>
                <option value="REVERSAL">Payment Reversal</option>
                <option value="LATE_FEE">Manual Late Fee</option>
              </select>
            </div>
            {(adjType === 'REFUND' || adjType === 'REVERSAL') && (
              <div>
                <label htmlFor="adj-payment" className="block text-xs font-semibold">
                  Target Payment Entry
                </label>
                <select
                  id="adj-payment"
                  required
                  value={adjPaymentId}
                  onChange={(e) => setAdjPaymentId(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                >
                  <option value="">Select payment entry…</option>
                  {payments
                    .filter(
                      (p) =>
                        p.studentId === adjustTargetInvoice.studentId &&
                        p.verificationStatus === 'VERIFIED'
                    )
                    .map((p) => (
                      <option key={p.id} value={p.id}>
                        {p.receiptNumber} — {p.currencyCode} {p.amount.toFixed(2)}
                      </option>
                    ))}
                </select>
              </div>
            )}
            <div>
              <label htmlFor="adj-amount" className="block text-xs font-semibold">
                Amount
              </label>
              <input
                id="adj-amount"
                type="number"
                step="0.01"
                min="0.01"
                required
                value={adjAmount}
                onChange={(e) => setAdjAmount(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
              />
            </div>
            <div>
              <label htmlFor="adj-reason" className="block text-xs font-semibold">
                Audit Reason
              </label>
              <input
                id="adj-reason"
                type="text"
                required
                value={adjReason}
                onChange={(e) => setAdjReason(e.target.value)}
                placeholder="Required explanation for ledger audit"
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setAdjustTargetInvoice(null)}
                className="rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={working}
                className="rounded-lg bg-[var(--tf-navy-800)] px-4 py-1.5 text-xs font-semibold text-white"
              >
                Apply Adjustment
              </button>
            </div>
          </form>
        </div>
      )}

      {scheduleConfigOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4"
          role="dialog"
          aria-modal="true"
          aria-label="Fee Reminder Schedule Rules"
        >
          <form
            onSubmit={(e) => {
              e.preventDefault();
              setWorking(true);
              void updateFeeReminderConfig(reminderConfig)
                .then((saved) => {
                  setReminderConfig(saved);
                  setScheduleConfigOpen(false);
                  setFeedback({ tone: 'present', text: 'Updated automatic fee reminder schedule rules.' });
                })
                .finally(() => setWorking(false));
            }}
            className="w-full max-w-md rounded-xl bg-white p-5 shadow-xl space-y-3 text-xs"
          >
            <h3 className="text-base font-bold text-[var(--tf-navy-900)]">
              Fee Reminder Schedule Rules
            </h3>
            <p className="text-slate-600">
              Defaults: 2 days before due date, on due date, 2 days after due date, and every 2 days thereafter while unpaid.
            </p>
            <label className="flex items-center gap-2 font-semibold">
              <input
                type="checkbox"
                checked={reminderConfig.remindersEnabled}
                onChange={(e) => setReminderConfig({ ...reminderConfig, remindersEnabled: e.target.checked })}
              />
              Enable Automatic Fee Reminders
            </label>
            <div className="grid gap-2.5 sm:grid-cols-2">
              <div>
                <label className="block font-semibold mb-1">Days Before Due Date</label>
                <input
                  type="number"
                  min={1}
                  max={14}
                  value={reminderConfig.upcomingDaysBefore}
                  onChange={(e) => setReminderConfig({ ...reminderConfig, upcomingDaysBefore: Number(e.target.value) })}
                  className="w-full rounded border border-slate-300 px-2.5 py-1.5 font-mono"
                />
              </div>
              <div>
                <label className="block font-semibold mb-1">Overdue Repeat (Days)</label>
                <input
                  type="number"
                  min={1}
                  max={14}
                  value={reminderConfig.overdueRepeatDays}
                  onChange={(e) => setReminderConfig({ ...reminderConfig, overdueRepeatDays: Number(e.target.value) })}
                  className="w-full rounded border border-slate-300 px-2.5 py-1.5 font-mono"
                />
              </div>
              <div>
                <label className="block font-semibold mb-1">Max Reminders / Invoice</label>
                <input
                  type="number"
                  min={1}
                  max={30}
                  value={reminderConfig.maxRemindersPerInvoice}
                  onChange={(e) => setReminderConfig({ ...reminderConfig, maxRemindersPerInvoice: Number(e.target.value) })}
                  className="w-full rounded border border-slate-300 px-2.5 py-1.5 font-mono"
                />
              </div>
              <div className="grid grid-cols-2 gap-1.5">
                <div>
                  <label className="block font-semibold mb-1">Quiet Start</label>
                  <input
                    type="text"
                    value={reminderConfig.quietHoursStart}
                    onChange={(e) => setReminderConfig({ ...reminderConfig, quietHoursStart: e.target.value })}
                    className="w-full rounded border border-slate-300 px-2 py-1.5 font-mono"
                  />
                </div>
                <div>
                  <label className="block font-semibold mb-1">Quiet End</label>
                  <input
                    type="text"
                    value={reminderConfig.quietHoursEnd}
                    onChange={(e) => setReminderConfig({ ...reminderConfig, quietHoursEnd: e.target.value })}
                    className="w-full rounded border border-slate-300 px-2 py-1.5 font-mono"
                  />
                </div>
              </div>
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setScheduleConfigOpen(false)}
                className="rounded-lg border border-slate-300 px-3 py-1.5 font-semibold"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={working}
                className="rounded-lg bg-[var(--tf-mode-primary)] px-4 py-1.5 font-semibold text-white"
              >
                Save Schedule Rules
              </button>
            </div>
          </form>
        </div>
      )}

      {extendTargetInvoice && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4"
          role="dialog"
          aria-modal="true"
          aria-label="Extend Invoice Due Date"
        >
          <form
            onSubmit={(e) => {
              e.preventDefault();
              setWorking(true);
              void extendInvoiceDueDate(extendTargetInvoice.id, extendDueDate, extendReason)
                .then(() => {
                  setExtendTargetInvoice(null);
                  setFeedback({ tone: 'present', text: `Due date extended for ${extendTargetInvoice.studentName}.` });
                  return loadWorkspace();
                })
                .finally(() => setWorking(false));
            }}
            className="w-full max-w-sm rounded-xl bg-white p-5 shadow-xl space-y-3 text-xs"
          >
            <h3 className="text-base font-bold text-[var(--tf-navy-900)]">
              Extend Due Date — {extendTargetInvoice.studentName}
            </h3>
            <div>
              <label className="block font-semibold mb-1">New Due Date *</label>
              <input
                type="date"
                required
                value={extendDueDate}
                onChange={(e) => setExtendDueDate(e.target.value)}
                className="w-full rounded border border-slate-300 px-3 py-2 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">Extension Note</label>
              <input
                type="text"
                value={extendReason}
                onChange={(e) => setExtendReason(e.target.value)}
                placeholder="Parent requested extension..."
                className="w-full rounded border border-slate-300 px-3 py-2"
              />
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setExtendTargetInvoice(null)}
                className="rounded-lg border border-slate-300 px-3 py-1.5 font-semibold"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={working}
                className="rounded-lg bg-[var(--tf-mode-primary)] px-4 py-1.5 font-semibold text-white"
              >
                Save New Due Date
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
