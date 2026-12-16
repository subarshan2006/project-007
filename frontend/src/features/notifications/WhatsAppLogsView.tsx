import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  FileText,
  MessageSquare,
  Plus,
  RefreshCw,
  Send,
  Settings,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { type BadgeTone, StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type DeliveryDashboardResponse,
  type NotificationStatus,
  type NotificationTemplateDto,
  type TemplateApprovalStatus,
  createNotificationTemplate,
  dispatchPendingNotifications,
  fetchDeliveryDashboard,
  fetchNotificationTemplates,
  retryFailedNotification,
  updateNotificationTemplate,
} from './notificationsApi';

const STATUS_BADGE_TONE: Record<NotificationStatus, BadgeTone> = {
  PENDING: 'late',
  QUEUED: 'finalized',
  SENT: 'finalized',
  DELIVERED: 'present',
  READ: 'present',
  FAILED: 'absent',
  CANCELLED: 'neutral',
};

const TEMPLATE_BADGE_TONE: Record<TemplateApprovalStatus, BadgeTone> = {
  DRAFT: 'neutral',
  PENDING_APPROVAL: 'late',
  APPROVED: 'present',
  REJECTED: 'absent',
};

const STATUS_FILTERS: Array<{ label: string; value: NotificationStatus | '' }> = [
  { label: 'All Logs', value: '' },
  { label: 'Queued', value: 'QUEUED' },
  { label: 'Sent', value: 'SENT' },
  { label: 'Delivered', value: 'DELIVERED' },
  { label: 'Read', value: 'READ' },
  { label: 'Failed', value: 'FAILED' },
  { label: 'Cancelled', value: 'CANCELLED' },
];

const EVENT_TYPE_OPTIONS: Array<{ label: string; value: string; placeholderHint: string }> = [
  {
    label: 'Absent Attendance',
    value: 'ATTENDANCE_ABSENT_FINALIZED',
    placeholderHint: '{{1}} student, {{2}} batch, {{3}} date, {{4}} centre',
  },
  {
    label: 'Fee Reminder',
    value: 'FEE_REMINDER',
    placeholderHint: '{{1}} student, {{2}} invoice, {{3}} currency, {{4}} amount, {{5}} dueDate, {{6}} centre',
  },
  {
    label: 'Payment Confirmation',
    value: 'PAYMENT_CONFIRMATION',
    placeholderHint: '{{1}} currency, {{2}} amount, {{3}} student, {{4}} receipt, {{5}} currency, {{6}} balance, {{7}} centre',
  },
  {
    label: 'Exam / Test Result',
    value: 'TEST_RESULT_PUBLISHED',
    placeholderHint: '{{1}} student, {{2}} marks, {{3}} maxMarks, {{4}} %, {{5}} grade, {{6}} subject, {{7}} test, {{8}} centre',
  },
  {
    label: 'Academic Remark',
    value: 'ACADEMIC_REMARK',
    placeholderHint: '{{1}} student, {{2}} centre, {{3}} remark text',
  },
  {
    label: 'Announcement',
    value: 'ANNOUNCEMENT',
    placeholderHint: '{{1}} centre, {{2}} title, {{3}} message body',
  },
  {
    label: 'Scheduled Fee Reminder',
    value: 'SCHEDULED_FEE_REMINDER',
    placeholderHint: '{{1}} centre, {{2}} reminder summary',
  },
];

export function WhatsAppLogsView({ onOpenSettings }: { onOpenSettings?: () => void }) {
  const [dashboard, setDashboard] = useState<DeliveryDashboardResponse | null>(null);
  const [templates, setTemplates] = useState<NotificationTemplateDto[]>([]);
  const [statusFilter, setStatusFilter] = useState<NotificationStatus | ''>('');
  const [eventTypeFilter, setEventTypeFilter] = useState<string>('');
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [dispatching, setDispatching] = useState(false);
  const [retryingId, setRetryingId] = useState<string | null>(null);
  const [updatingTplId, setUpdatingTplId] = useState<string | null>(null);

  const [showNewTemplateForm, setShowNewTemplateForm] = useState(false);
  const [tplCode, setTplCode] = useState('');
  const [tplName, setTplName] = useState('');
  const [tplProviderName, setTplProviderName] = useState('');
  const [tplLanguage, setTplLanguage] = useState('en');
  const [tplEventType, setTplEventType] = useState('ATTENDANCE_ABSENT_FINALIZED');
  const [tplBody, setTplBody] = useState(
    'Hello, {{1}} was marked absent for {{2}} on {{3}} ({{4}}).'
  );
  const [tplInitialStatus, setTplInitialStatus] = useState<TemplateApprovalStatus>('DRAFT');
  const [creatingTpl, setCreatingTpl] = useState(false);

  const [feedback, setFeedback] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [dashRes, tplList] = await Promise.all([
        fetchDeliveryDashboard({
          status: statusFilter,
          eventType: eventTypeFilter || undefined,
          page,
          size: 15,
        }),
        fetchNotificationTemplates(),
      ]);
      setDashboard(dashRes);
      setTemplates(tplList);
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load WhatsApp logs.',
      });
    } finally {
      setLoading(false);
    }
  }, [eventTypeFilter, page, statusFilter]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleDispatchNow = async () => {
    setDispatching(true);
    setFeedback(null);
    try {
      const summary = await dispatchPendingNotifications();
      setFeedback({
        tone: 'present',
        text: `Queue processed: ${summary.outboxEventsProcessed} outbox event(s), ${summary.sentCount} sent, ${summary.scheduledRetryCount} retry scheduled, ${summary.failedCount} failed, ${summary.cancelledCount} cancelled.`,
      });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to dispatch WhatsApp queue.',
      });
    } finally {
      setDispatching(false);
    }
  };

  const handleRetryNotification = async (notificationId: string) => {
    setRetryingId(notificationId);
    setFeedback(null);
    try {
      await retryFailedNotification(notificationId);
      setFeedback({
        tone: 'present',
        text: 'Notification re-queued. Click Process Queue Now to dispatch immediately.',
      });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Retry could not be queued.',
      });
    } finally {
      setRetryingId(null);
    }
  };

  const handleTemplateStatusChange = async (
    templateId: string,
    nextStatus: TemplateApprovalStatus
  ) => {
    setUpdatingTplId(templateId);
    setFeedback(null);
    try {
      await updateNotificationTemplate(templateId, { approvalStatus: nextStatus });
      setFeedback({
        tone: 'present',
        text: `Template approval status updated to ${nextStatus}.`,
      });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to update template status.',
      });
    } finally {
      setUpdatingTplId(null);
    }
  };

  const handleCreateTemplate = async (e: React.FormEvent) => {
    e.preventDefault();
    setCreatingTpl(true);
    setFeedback(null);
    try {
      await createNotificationTemplate({
        code: tplCode,
        name: tplName,
        providerTemplateName: tplProviderName,
        languageCode: tplLanguage,
        eventType: tplEventType,
        bodyTemplate: tplBody,
        approvalStatus: tplInitialStatus,
        active: true,
      });
      setTplCode('');
      setTplName('');
      setTplProviderName('');
      setShowNewTemplateForm(false);
      setFeedback({ tone: 'present', text: 'WhatsApp notification template created.' });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to create template.',
      });
    } finally {
      setCreatingTpl(false);
    }
  };

  const counts = dashboard?.counts;

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">
            WhatsApp Automation & Delivery Logs
          </h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Track attendance, fee, academic, and announcement WhatsApp deliveries across all lifecycle states and manage approved Cloud API templates.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={handleDispatchNow}
            disabled={dispatching}
            className="inline-flex items-center gap-2 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-60"
          >
            <Send className="h-4 w-4" aria-hidden="true" />
            {dispatching ? 'Dispatching…' : 'Process Queue Now'}
          </button>
          <button
            type="button"
            onClick={() => void loadData()}
            disabled={loading}
            className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm font-medium text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)]"
          >
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
            Refresh
          </button>
        </div>
      </div>

      {/* Disabled Centre Prompt */}
      {dashboard && !dashboard.whatsappEnabled && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[#FCD34D] bg-[#FFFBEB] px-4 py-3 text-sm text-[#92400E]">
          <div>
            <span className="font-semibold">WhatsApp automation is currently turned off</span> in Centre Settings. Finalized absent alerts will be marked <span className="font-mono font-semibold">CANCELLED (WHATSAPP_DISABLED)</span> until enabled.
          </div>
          {onOpenSettings && (
            <button
              type="button"
              onClick={onOpenSettings}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#F59E0B] bg-white px-3 py-1.5 text-xs font-semibold text-[#92400E] hover:bg-[#FEF3C7]"
            >
              <Settings className="h-3.5 w-3.5" aria-hidden="true" />
              Enable in Centre Settings
            </button>
          )}
        </div>
      )}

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

      {/* 7-State Status Summary Counters */}
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
        {[
          { label: 'Pending', value: counts?.pending ?? 0, tone: 'late' as BadgeTone },
          { label: 'Queued', value: counts?.queued ?? 0, tone: 'finalized' as BadgeTone },
          { label: 'Sent', value: counts?.sent ?? 0, tone: 'finalized' as BadgeTone },
          { label: 'Delivered', value: counts?.delivered ?? 0, tone: 'present' as BadgeTone },
          { label: 'Read', value: counts?.read ?? 0, tone: 'present' as BadgeTone },
          { label: 'Failed', value: counts?.failed ?? 0, tone: 'absent' as BadgeTone },
          { label: 'Cancelled', value: counts?.cancelled ?? 0, tone: 'neutral' as BadgeTone },
        ].map((card) => (
          <div
            key={card.label}
            className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-3.5"
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                {card.label}
              </span>
              <StatusBadge tone={card.tone}>{card.label}</StatusBadge>
            </div>
            <div className="mt-2 font-mono text-xl font-bold text-[var(--tf-navy-900)]">
              {card.value}
            </div>
          </div>
        ))}
      </div>

      {/* Delivery Logs Section */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <MessageSquare className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            Delivery Logs ({dashboard?.totalElements ?? 0})
          </h2>

          <div className="flex flex-wrap items-center gap-2">
            <select
              aria-label="Filter by notification category"
              value={eventTypeFilter}
              onChange={(e) => {
                setEventTypeFilter(e.target.value);
                setPage(0);
              }}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-navy-800)]"
            >
              <option value="">All Categories</option>
              {EVENT_TYPE_OPTIONS.map((opt) => (
                <option key={opt.value} value={opt.value}>
                  {opt.label}
                </option>
              ))}
            </select>
            <div className="flex flex-wrap gap-1.5">
              {STATUS_FILTERS.map((f) => {
                const active = statusFilter === f.value;
                return (
                  <button
                    key={f.label}
                    type="button"
                    onClick={() => {
                      setStatusFilter(f.value);
                      setPage(0);
                    }}
                    className={`rounded-lg px-3 py-1 text-xs font-semibold border transition ${
                      active
                        ? 'bg-[var(--tf-navy-800)] text-white border-[var(--tf-navy-800)]'
                        : 'bg-white text-[var(--tf-text-secondary)] border-[var(--tf-border-input)] hover:bg-[var(--tf-bg-subtle)]'
                    }`}
                  >
                    {f.label}
                  </button>
                );
              })}
            </div>
          </div>
        </div>

        {loading && !dashboard ? (
          <div className="py-8 text-center text-sm text-[var(--tf-text-muted)]">
            Loading WhatsApp delivery history…
          </div>
        ) : dashboard && dashboard.items.length > 0 ? (
          <div className="space-y-3">
            {dashboard.items.map((item) => (
              <div
                key={item.id}
                className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4 space-y-2"
              >
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-semibold text-[var(--tf-navy-900)]">
                        {item.studentName}
                      </span>
                      <span className="rounded bg-white px-2 py-0.5 font-mono text-[11px] font-semibold text-[var(--tf-blue-700)] border border-[var(--tf-border-subtle)]">
                        {item.eventType}
                      </span>
                      {item.guardianName && (
                        <span className="text-xs text-[var(--tf-text-secondary)]">
                          → Guardian: <span className="font-medium">{item.guardianName}</span>
                        </span>
                      )}
                      {item.recipientPhone && (
                        <span className="font-mono text-xs text-[var(--tf-text-secondary)]">
                          ({item.recipientPhone})
                        </span>
                      )}
                    </div>
                    <div className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                      {item.renderedMessage ?? 'No template body rendered.'}
                    </div>
                  </div>

                  <div className="flex items-center gap-2">
                    <StatusBadge tone={STATUS_BADGE_TONE[item.status]}>{item.status}</StatusBadge>
                    {item.status === 'FAILED' && (
                      <button
                        type="button"
                        onClick={() => handleRetryNotification(item.id)}
                        disabled={retryingId === item.id}
                        className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-blue-600)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-blue-700)] hover:bg-[#EFF6FF] disabled:opacity-60"
                      >
                        <RefreshCw className="h-3 w-3" aria-hidden="true" />
                        {retryingId === item.id ? 'Queuing…' : 'Retry'}
                      </button>
                    )}
                  </div>
                </div>

                {(item.failureCode || item.failureReason) && (
                  <div className="rounded border border-[#FECACA] bg-[#FEF2F2] px-3 py-1.5 text-xs text-[#991B1B]">
                    <span className="font-mono font-semibold">{item.failureCode ?? 'ERROR'}:</span>{' '}
                    {item.failureReason}
                  </div>
                )}

                <div className="flex flex-wrap items-center gap-4 text-[11px] text-[var(--tf-text-muted)]">
                  <span>Template: {item.templateName ?? 'N/A'} ({item.languageCode})</span>
                  <span>Retries: {item.retryCount}/{item.maxRetries}</span>
                  {item.providerMessageId && (
                    <span className="font-mono">Msg ID: {item.providerMessageId}</span>
                  )}
                  {item.attempts.length > 0 && (
                    <span>Attempts logged: {item.attempts.length}</span>
                  )}
                  <span className="font-mono">Created: {item.createdAt}</span>
                </div>
              </div>
            ))}

            <div className="flex items-center justify-between pt-2 text-xs text-[var(--tf-text-secondary)]">
              <span>
                Page {dashboard.page + 1} of {Math.max(dashboard.totalPages, 1)}
              </span>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={!dashboard.hasPrevious}
                  onClick={() => setPage((p) => Math.max(p - 1, 0))}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1 disabled:opacity-50"
                >
                  Previous
                </button>
                <button
                  type="button"
                  disabled={!dashboard.hasNext}
                  onClick={() => setPage((p) => p + 1)}
                  className="rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1 disabled:opacity-50"
                >
                  Next
                </button>
              </div>
            </div>
          </div>
        ) : (
          <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-8 text-center text-sm text-[var(--tf-text-muted)]">
            No WhatsApp notifications match the selected status filter yet. Finalizing attendance with an absent student automatically queues alerts.
          </div>
        )}
      </section>

      {/* Approved Templates Section */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <FileText className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            Notification Templates ({templates.length})
          </h2>
          <button
            type="button"
            onClick={() => setShowNewTemplateForm((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-blue-600)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-blue-700)] hover:bg-[#EFF6FF]"
          >
            <Plus className="h-3.5 w-3.5" aria-hidden="true" />
            {showNewTemplateForm ? 'Cancel' : 'Add Template'}
          </button>
        </div>

        {showNewTemplateForm && (
          <form
            onSubmit={handleCreateTemplate}
            className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4 grid gap-3 sm:grid-cols-2"
          >
            <div>
              <label htmlFor="tpl-code" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                Template Code
              </label>
              <input
                id="tpl-code"
                type="text"
                required
                placeholder="ABSENT_ALERT_HI"
                value={tplCode}
                onChange={(e) => setTplCode(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm font-mono"
              />
            </div>
            <div>
              <label htmlFor="tpl-name" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                Display Name
              </label>
              <input
                id="tpl-name"
                type="text"
                required
                placeholder="Hindi Absent Alert"
                value={tplName}
                onChange={(e) => setTplName(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
              />
            </div>
            <div>
              <label htmlFor="tpl-provider" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                Meta Provider Template Name
              </label>
              <input
                id="tpl-provider"
                type="text"
                required
                placeholder="tutorflow_absent_alert_hi"
                value={tplProviderName}
                onChange={(e) => setTplProviderName(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm font-mono"
              />
            </div>
            <div className="grid grid-cols-3 gap-2 sm:col-span-2">
              <div>
                <label htmlFor="tpl-event-type" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                  Event Type
                </label>
                <select
                  id="tpl-event-type"
                  value={tplEventType}
                  onChange={(e) => setTplEventType(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-sm"
                >
                  {EVENT_TYPE_OPTIONS.map((opt) => (
                    <option key={opt.value} value={opt.value}>
                      {opt.label}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="tpl-lang" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                  Language
                </label>
                <input
                  id="tpl-lang"
                  type="text"
                  required
                  value={tplLanguage}
                  onChange={(e) => setTplLanguage(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm font-mono"
                />
              </div>
              <div>
                <label htmlFor="tpl-status" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                  Approval Status
                </label>
                <select
                  id="tpl-status"
                  value={tplInitialStatus}
                  onChange={(e) => setTplInitialStatus(e.target.value as TemplateApprovalStatus)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-sm"
                >
                  <option value="DRAFT">DRAFT</option>
                  <option value="PENDING_APPROVAL">PENDING_APPROVAL</option>
                  <option value="APPROVED">APPROVED</option>
                </select>
              </div>
            </div>
            <div className="sm:col-span-2">
              <label htmlFor="tpl-body" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
                Body Template ({EVENT_TYPE_OPTIONS.find((o) => o.value === tplEventType)?.placeholderHint ?? '{{1}}'})
              </label>
              <textarea
                id="tpl-body"
                required
                rows={2}
                value={tplBody}
                onChange={(e) => setTplBody(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
              />
            </div>
            <div className="sm:col-span-2 flex justify-end">
              <button
                type="submit"
                disabled={creatingTpl}
                className="rounded-lg bg-[var(--tf-mode-primary)] px-4 py-1.5 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-60"
              >
                {creatingTpl ? 'Creating…' : 'Create Template'}
              </button>
            </div>
          </form>
        )}

        <div className="space-y-2.5">
          {templates.map((tpl) => (
            <div
              key={tpl.id}
              className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] p-3"
            >
              <div className="space-y-0.5">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-xs font-semibold text-[var(--tf-navy-900)]">
                    {tpl.code}
                  </span>
                  <span className="text-sm font-medium text-[var(--tf-text-primary)]">{tpl.name}</span>
                  <span className="font-mono text-xs text-[var(--tf-text-muted)]">
                    [{tpl.languageCode}]
                  </span>
                  <span className="rounded bg-[var(--tf-bg-subtle)] px-2 py-0.5 font-mono text-[11px] text-[var(--tf-text-secondary)]">
                    {tpl.eventType}
                  </span>
                  <StatusBadge tone={TEMPLATE_BADGE_TONE[tpl.approvalStatus]}>
                    {tpl.approvalStatus}
                  </StatusBadge>
                </div>
                <div className="text-xs text-[var(--tf-text-secondary)]">{tpl.bodyTemplate}</div>
              </div>

              <div className="flex items-center gap-2">
                {tpl.approvalStatus !== 'APPROVED' && (
                  <button
                    type="button"
                    disabled={updatingTplId === tpl.id}
                    onClick={() => handleTemplateStatusChange(tpl.id, 'APPROVED')}
                    className="rounded-lg border border-[#16A34A] bg-white px-2.5 py-1 text-xs font-semibold text-[#15803D] hover:bg-[#DCFCE7] disabled:opacity-50"
                  >
                    Approve Template
                  </button>
                )}
                {tpl.approvalStatus === 'APPROVED' && (
                  <button
                    type="button"
                    disabled={updatingTplId === tpl.id}
                    onClick={() => handleTemplateStatusChange(tpl.id, 'REJECTED')}
                    className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-medium text-[var(--tf-text-secondary)] hover:bg-[var(--tf-bg-subtle)] disabled:opacity-50"
                  >
                    Mark Rejected
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
