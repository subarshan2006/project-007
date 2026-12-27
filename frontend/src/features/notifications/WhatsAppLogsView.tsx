import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  FileText,
  ListPlus,
  MessageSquare,
  Plus,
  QrCode,
  RefreshCw,
  Send,
  Settings,
  Smartphone,
  Unplug,
  Users,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { updateCurrentCentre } from '../../shared/auth/authApi';
import { fetchStudents, type LinkedGuardianSummary, type StudentDto } from '../students/studentsApi';
import { type BadgeTone, StatusBadge } from '../../shared/ui/StatusBadge';
import { ChatbotConsolePanel } from './ChatbotConsolePanel';
import {
  type DeliveryDashboardResponse,
  type NotificationStatus,
  type NotificationTemplateDto,
  type TemplateApprovalStatus,
  type WhatsAppConnectionStatus,
  type WhatsAppSessionDto,
  connectWhatsAppQr,
  createNotificationTemplate,
  disconnectWhatsAppQr,
  dispatchPendingNotifications,
  fetchDeliveryDashboard,
  fetchNotificationTemplates,
  fetchWhatsAppSessionStatus,
  queueStudentWhatsAppMessages,
  retryFailedNotification,
  sendWhatsAppTestMessage,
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

const CONNECTION_BADGE_TONE: Record<WhatsAppConnectionStatus, BadgeTone> = {
  CONNECTED: 'present',
  QR_READY: 'late',
  CONNECTING: 'finalized',
  DISCONNECTED: 'neutral',
  ERROR: 'absent',
};

const CONNECTION_LABEL: Record<WhatsAppConnectionStatus, string> = {
  CONNECTED: 'Connected',
  QR_READY: 'Scan QR Code',
  CONNECTING: 'Connecting…',
  DISCONNECTED: 'Not Connected',
  ERROR: 'Connection Error',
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
    label: 'Fee Reminder (2 Days Early)',
    value: 'FEE_REMINDER_UPCOMING',
    placeholderHint: '{{1}} student, {{2}} invoice, {{3}} currency, {{4}} amount, {{5}} dueDate, {{6}} centre',
  },
  {
    label: 'Fee Paying Day Reminder',
    value: 'FEE_REMINDER_DUE_DATE',
    placeholderHint: '{{1}} student, {{2}} invoice, {{3}} currency, {{4}} amount, {{5}} dueDate, {{6}} centre',
  },
  {
    label: 'Fee Overdue Notice',
    value: 'FEE_REMINDER_OVERDUE',
    placeholderHint: '{{1}} student, {{2}} invoice, {{3}} currency, {{4}} amount, {{5}} dueDate, {{6}} centre',
  },
  {
    label: 'Fee Reminder (Legacy / Fallback)',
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
  {
    label: 'Direct Student Message',
    value: 'MANUAL_STUDENT_MESSAGE',
    placeholderHint: '{{1}} personalized message',
  },
  {
    label: 'End-of-Session Update',
    value: 'SESSION_UPDATE',
    placeholderHint: '{{1}} student, {{2}} batch, {{3}} date, {{4}} topics, {{5}} session covered, {{6}} homework, {{7}} centre',
  },
];

function resolveEligibleParent(student: StudentDto): LinkedGuardianSummary | null {
  const eligible = student.guardians.filter(
    (g) => g.receivesNotifications && g.whatsappEnabled && g.consentStatus === 'OPTED_IN'
  );
  if (eligible.length === 0) {
    return null;
  }
  return eligible.find((g) => g.primaryContact) ?? eligible[0];
}

export function WhatsAppLogsView({ onOpenSettings }: { onOpenSettings?: () => void }) {
  const [dashboard, setDashboard] = useState<DeliveryDashboardResponse | null>(null);
  const [templates, setTemplates] = useState<NotificationTemplateDto[]>([]);
  const [waSession, setWaSession] = useState<WhatsAppSessionDto | null>(null);
  const [connectingQr, setConnectingQr] = useState(false);
  const [disconnectingQr, setDisconnectingQr] = useState(false);
  const [enablingWhatsapp, setEnablingWhatsapp] = useState(false);
  const [testPhone, setTestPhone] = useState('');
  const [testMessage, setTestMessage] = useState('Hello from TutorFlow! Your WhatsApp number is connected.');
  const [sendingTest, setSendingTest] = useState(false);
  const [students, setStudents] = useState<StudentDto[]>([]);
  const [studentSearch, setStudentSearch] = useState('');
  const [selectedStudentIds, setSelectedStudentIds] = useState<string[]>([]);
  const [studentMessage, setStudentMessage] = useState(
    'Hello {{guardian}}, important update for {{student}} from {{centre}}.'
  );
  const [queueingStudents, setQueueingStudents] = useState(false);
  const [awaitingDeliveryRefresh, setAwaitingDeliveryRefresh] = useState(false);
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
      const [dashRes, tplList, sessionRes, studentRes] = await Promise.all([
        fetchDeliveryDashboard({
          status: statusFilter,
          eventType: eventTypeFilter || undefined,
          page,
          size: 15,
        }),
        fetchNotificationTemplates(),
        fetchWhatsAppSessionStatus().catch(() => null),
        fetchStudents({ status: 'ACTIVE', size: 100 }).catch(() => null),
      ]);
      setDashboard(dashRes);
      setTemplates(tplList);
      if (sessionRes) {
        setWaSession(sessionRes);
      }
      if (studentRes) {
        setStudents(studentRes.items);
      }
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

  useEffect(() => {
    if (!awaitingDeliveryRefresh) {
      return;
    }
    let ticks = 0;
    const timer = window.setInterval(() => {
      ticks += 1;
      void fetchDeliveryDashboard({
        status: statusFilter,
        eventType: eventTypeFilter || undefined,
        page,
        size: 15,
      })
        .then((dashRes) => {
          setDashboard(dashRes);
          if ((dashRes.counts.queued === 0 && dashRes.counts.sent === 0) || ticks >= 10) {
            setAwaitingDeliveryRefresh(false);
          }
        })
        .catch(() => {
          if (ticks >= 10) {
            setAwaitingDeliveryRefresh(false);
          }
        });
    }, 3000);
    return () => window.clearInterval(timer);
  }, [awaitingDeliveryRefresh, eventTypeFilter, page, statusFilter]);

  useEffect(() => {
    if (!waSession || (waSession.status !== 'CONNECTING' && waSession.status !== 'QR_READY')) {
      return;
    }
    const timer = window.setInterval(() => {
      void fetchWhatsAppSessionStatus()
        .then((next) => {
          setWaSession(next);
          if (next.status === 'CONNECTED') {
            setFeedback({
              tone: 'present',
              text: `WhatsApp connected${next.phoneNumber ? ` (${next.phoneNumber})` : ''}. Queued messages will now deliver from your number.`,
            });
          }
        })
        .catch(() => {
          // Keep current state on transient poll errors
        });
    }, 2500);
    return () => window.clearInterval(timer);
  }, [waSession]);

  const handleConnectQr = async () => {
    setConnectingQr(true);
    setFeedback(null);
    try {
      const next = await connectWhatsAppQr();
      setWaSession(next);
      if (next.status === 'CONNECTED') {
        setFeedback({
          tone: 'present',
          text: `WhatsApp already connected${next.phoneNumber ? ` (${next.phoneNumber})` : ''}.`,
        });
      }
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to start WhatsApp QR session.',
      });
    } finally {
      setConnectingQr(false);
    }
  };

  const handleDisconnectQr = async () => {
    setDisconnectingQr(true);
    setFeedback(null);
    try {
      const next = await disconnectWhatsAppQr();
      setWaSession(next);
      setFeedback({ tone: 'present', text: 'WhatsApp QR number disconnected.' });
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to disconnect WhatsApp session.',
      });
    } finally {
      setDisconnectingQr(false);
    }
  };

  const handleEnableAutomation = async () => {
    setEnablingWhatsapp(true);
    setFeedback(null);
    try {
      await updateCurrentCentre({ whatsappEnabled: true });
      setFeedback({ tone: 'present', text: 'WhatsApp automation enabled for this centre.' });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to enable WhatsApp automation.',
      });
    } finally {
      setEnablingWhatsapp(false);
    }
  };

  const handleSendTest = async (e: React.FormEvent) => {
    e.preventDefault();
    setSendingTest(true);
    setFeedback(null);
    try {
      const res = await sendWhatsAppTestMessage({
        recipientPhone: testPhone,
        message: testMessage,
      });
      if (res.sent) {
        setFeedback({
          tone: 'present',
          text: `Test WhatsApp message sent to ${res.recipientPhone}${res.providerMessageId ? ` (ID: ${res.providerMessageId})` : ''}.`,
        });
      } else {
        setFeedback({
          tone: 'absent',
          text: `${res.errorCode ?? 'SEND_FAILED'}: ${res.errorMessage ?? 'Message could not be sent.'}`,
        });
      }
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to send test WhatsApp message.',
      });
    } finally {
      setSendingTest(false);
    }
  };

  const handleDispatchNow = async () => {
    setDispatching(true);
    setFeedback(null);
    try {
      const summary = await dispatchPendingNotifications();
      setFeedback({
        tone: 'present',
        text: `Queue processed: ${summary.outboxEventsProcessed} outbox event(s), ${summary.sentCount} sent, ${summary.scheduledRetryCount} retry scheduled, ${summary.failedCount} failed, ${summary.cancelledCount} cancelled.`,
      });
      if (summary.sentCount > 0) {
        setAwaitingDeliveryRefresh(true);
      }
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

  const handleQueueForStudents = async (e: React.FormEvent) => {
    e.preventDefault();
    if (selectedStudentIds.length === 0) {
      setFeedback({ tone: 'absent', text: 'Select at least one student to queue WhatsApp messages.' });
      return;
    }
    setQueueingStudents(true);
    setFeedback(null);
    try {
      const summary = await queueStudentWhatsAppMessages({
        studentIds: selectedStudentIds,
        message: studentMessage,
      });
      setFeedback({
        tone: summary.queuedCount > 0 ? 'present' : 'absent',
        text: `Queued ${summary.queuedCount} separate message(s) for ${summary.requestedCount} student(s)${summary.failedCount > 0 ? ` (${summary.failedCount} failed consent/phone checks)` : ''}. Click Send Queue Now to deliver to parents.`,
      });
      await loadData();
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to queue student WhatsApp messages.',
      });
    } finally {
      setQueueingStudents(false);
    }
  };

  const toggleStudentSelection = (studentId: string) => {
    setSelectedStudentIds((prev) =>
      prev.includes(studentId) ? prev.filter((id) => id !== studentId) : [...prev, studentId]
    );
  };

  const selectAllEligibleStudents = () => {
    const eligibleIds = students
      .filter((s) => resolveEligibleParent(s) !== null)
      .map((s) => s.id);
    setSelectedStudentIds(eligibleIds);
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

      {/* WhatsApp QR Connection Card */}
      {waSession && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="space-y-1">
              <div className="flex flex-wrap items-center gap-2">
                <Smartphone className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
                <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                  WhatsApp Number Connection (QR)
                </h2>
                <StatusBadge tone={CONNECTION_BADGE_TONE[waSession.status]}>
                  {CONNECTION_LABEL[waSession.status]}
                </StatusBadge>
              </div>
              <p className="text-xs text-[var(--tf-text-secondary)]">
                Link your WhatsApp number by scanning a QR code (Linked Devices) so queued notifications send directly from your number.
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {(waSession.status === 'DISCONNECTED' || waSession.status === 'ERROR') && (
                <button
                  type="button"
                  onClick={() => void handleConnectQr()}
                  disabled={connectingQr || !waSession.bridgeEnabled}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-navy-800)] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-navy-900)] disabled:opacity-60"
                >
                  <QrCode className="h-3.5 w-3.5" aria-hidden="true" />
                  {connectingQr ? 'Starting QR…' : 'Connect WhatsApp (QR)'}
                </button>
              )}
              {(waSession.status === 'CONNECTING' || waSession.status === 'QR_READY') && (
                <>
                  <button
                    type="button"
                    onClick={() => void handleConnectQr()}
                    disabled={connectingQr}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)]"
                  >
                    <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                    Refresh QR
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleDisconnectQr()}
                    disabled={disconnectingQr}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] px-3 py-1.5 text-xs font-semibold text-[#991B1B] hover:bg-red-200"
                  >
                    Cancel
                  </button>
                </>
              )}
              {waSession.status === 'CONNECTED' && (
                <button
                  type="button"
                  onClick={() => void handleDisconnectQr()}
                  disabled={disconnectingQr}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] px-3 py-1.5 text-xs font-semibold text-[#991B1B] hover:bg-red-200 disabled:opacity-60"
                >
                  <Unplug className="h-3.5 w-3.5" aria-hidden="true" />
                  {disconnectingQr ? 'Disconnecting…' : 'Disconnect'}
                </button>
              )}
            </div>
          </div>

          {!waSession.bridgeAvailable && waSession.lastError && (
            <div className="rounded-lg border border-[#FCD34D] bg-[#FFFBEB] px-3.5 py-2.5 text-xs text-[#92400E]">
              <span className="font-semibold">QR Bridge Offline:</span> {waSession.lastError}{' '}
              Run <span className="font-mono font-semibold">cd whatsapp-bridge && npm start</span> to enable live QR scanning.
            </div>
          )}

          {waSession.bridgeAvailable && waSession.status === 'ERROR' && waSession.lastError && (
            <div className="rounded-lg border border-[#FCA5A5] bg-[#FEF2F2] px-3.5 py-2 text-xs text-[#991B1B]">
              {waSession.lastError}
            </div>
          )}

          {(waSession.status === 'CONNECTING' || waSession.status === 'QR_READY') && (
            <div className="flex flex-wrap items-center gap-6 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4">
              {waSession.qrCodeDataUrl ? (
                <img
                  src={waSession.qrCodeDataUrl}
                  alt="WhatsApp QR Code"
                  className="h-48 w-48 rounded-lg border border-[var(--tf-border-subtle)] bg-white p-2"
                />
              ) : (
                <div className="flex h-48 w-48 items-center justify-center rounded-lg border border-dashed border-[var(--tf-border-input)] bg-white text-xs text-[var(--tf-text-muted)]">
                  Generating QR code…
                </div>
              )}
              <div className="space-y-2 text-xs text-[var(--tf-text-secondary)] max-w-md">
                <p className="text-sm font-semibold text-[var(--tf-navy-900)]">
                  Scan this QR code with your phone
                </p>
                <ol className="list-decimal pl-4 space-y-1">
                  <li>Open <span className="font-semibold">WhatsApp</span> on your mobile phone.</li>
                  <li>Go to <span className="font-semibold">Settings / Menu → Linked Devices</span>.</li>
                  <li>Tap <span className="font-semibold">Link a Device</span> and point your camera at this QR code.</li>
                </ol>
                <p className="text-[11px] text-[var(--tf-text-muted)]">
                  This status refreshes automatically every few seconds once scanned.
                </p>
              </div>
            </div>
          )}

          {waSession.status === 'CONNECTED' && (
            <div className="space-y-3 rounded-lg border border-[#86EFAC] bg-[#F0FDF4] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[#166534]">
                <div>
                  <span className="font-semibold">Linked WhatsApp Number:</span>{' '}
                  <span className="font-mono font-bold">{waSession.phoneNumber ?? 'Connected'}</span>
                  {waSession.displayName && (
                    <span className="ml-2 text-[#15803D]">({waSession.displayName})</span>
                  )}
                </div>
                <span className="font-medium">
                  Active queue route: WhatsApp QR Web
                </span>
              </div>

              <form onSubmit={handleSendTest} className="flex flex-wrap items-end gap-2 pt-2 border-t border-[#BBF7D0]">
                <div className="min-w-[180px]">
                  <label htmlFor="wa-test-phone" className="block text-[11px] font-semibold text-[#166534]">
                    Test Recipient Phone
                  </label>
                  <input
                    id="wa-test-phone"
                    type="tel"
                    required
                    placeholder="+919876543210"
                    value={testPhone}
                    onChange={(e) => setTestPhone(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[#86EFAC] bg-white px-2.5 py-1.5 text-xs font-mono"
                  />
                </div>
                <div className="flex-1 min-w-[220px]">
                  <label htmlFor="wa-test-msg" className="block text-[11px] font-semibold text-[#166534]">
                    Test Message
                  </label>
                  <input
                    id="wa-test-msg"
                    type="text"
                    required
                    value={testMessage}
                    onChange={(e) => setTestMessage(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[#86EFAC] bg-white px-2.5 py-1.5 text-xs"
                  />
                </div>
                <button
                  type="submit"
                  disabled={sendingTest}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[#15803D] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[#166534] disabled:opacity-60"
                >
                  <Send className="h-3.5 w-3.5" aria-hidden="true" />
                  {sendingTest ? 'Sending…' : 'Send Test'}
                </button>
              </form>
            </div>
          )}
        </section>
      )}

      {/* Disabled Centre Prompt */}
      {dashboard && !dashboard.whatsappEnabled && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[#FCD34D] bg-[#FFFBEB] px-4 py-3 text-sm text-[#92400E]">
          <div>
            <span className="font-semibold">WhatsApp automation is currently turned off</span> in Centre Settings. Finalized absent alerts will be marked <span className="font-mono font-semibold">CANCELLED (WHATSAPP_DISABLED)</span> until enabled.
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => void handleEnableAutomation()}
              disabled={enablingWhatsapp}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[#D97706] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[#B45309] disabled:opacity-60"
            >
              {enablingWhatsapp ? 'Enabling…' : 'Enable Automation'}
            </button>
            {onOpenSettings && (
              <button
                type="button"
                onClick={onOpenSettings}
                className="inline-flex items-center gap-1.5 rounded-lg border border-[#F59E0B] bg-white px-3 py-1.5 text-xs font-semibold text-[#92400E] hover:bg-[#FEF3C7]"
              >
                <Settings className="h-3.5 w-3.5" aria-hidden="true" />
                Centre Settings
              </button>
            )}
          </div>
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

      {/* Per-Student Queue & Send Composer */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Users className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
              Send Separate WhatsApp Message per Student (Queue → Sent → Delivered)
            </h2>
            <p className="text-xs text-[var(--tf-text-secondary)]">
              Select students to queue an individual personalized message for each parent&apos;s WhatsApp number, then dispatch the queue.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={selectAllEligibleStudents}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[var(--tf-navy-800)] hover:bg-[var(--tf-bg-subtle)]"
            >
              Select All Ready
            </button>
            <button
              type="button"
              onClick={() => setSelectedStudentIds([])}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-medium text-[var(--tf-text-secondary)] hover:bg-[var(--tf-bg-subtle)]"
            >
              Clear ({selectedStudentIds.length})
            </button>
          </div>
        </div>

        <form onSubmit={handleQueueForStudents} className="grid gap-4 lg:grid-cols-2">
          <div className="space-y-2">
            <input
              type="search"
              aria-label="Filter students for WhatsApp queue"
              placeholder="Search student or parent phone…"
              value={studentSearch}
              onChange={(e) => setStudentSearch(e.target.value)}
              className="w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs"
            />
            <div className="max-h-48 overflow-y-auto rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] divide-y divide-[var(--tf-border-subtle)]">
              {students
                .filter((s) => {
                  const q = studentSearch.trim().toLowerCase();
                  if (!q) return true;
                  const parent = resolveEligibleParent(s) ?? s.guardians[0];
                  return (
                    s.fullName.toLowerCase().includes(q) ||
                    (parent?.fullName ?? '').toLowerCase().includes(q) ||
                    (parent?.whatsappNumber ?? parent?.primaryPhone ?? '').toLowerCase().includes(q)
                  );
                })
                .map((s) => {
                  const eligibleParent = resolveEligibleParent(s);
                  const displayParent = eligibleParent ?? s.guardians[0];
                  const phone = displayParent?.whatsappNumber || displayParent?.primaryPhone || 'No phone';
                  const checked = selectedStudentIds.includes(s.id);
                  return (
                    <label
                      key={s.id}
                      className="flex items-center justify-between gap-2 px-3 py-2 text-xs cursor-pointer hover:bg-white"
                    >
                      <span className="flex items-center gap-2 min-w-0">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => toggleStudentSelection(s.id)}
                          className="h-3.5 w-3.5 rounded border-[var(--tf-border-input)]"
                        />
                        <span className="font-semibold text-[var(--tf-navy-900)] truncate">
                          {s.fullName}
                        </span>
                        <span className="text-[var(--tf-text-secondary)] truncate">
                          → {displayParent ? `${displayParent.fullName} (${phone})` : 'No guardian'}
                        </span>
                      </span>
                      <StatusBadge tone={eligibleParent ? 'present' : 'neutral'}>
                        {eligibleParent ? 'Ready' : 'No Opt-In'}
                      </StatusBadge>
                    </label>
                  );
                })}
              {students.length === 0 && (
                <div className="px-3 py-4 text-center text-xs text-[var(--tf-text-muted)]">
                  No active students loaded yet.
                </div>
              )}
            </div>
          </div>

          <div className="flex flex-col justify-between gap-3">
            <div className="space-y-1.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label htmlFor="wa-student-msg" className="text-xs font-semibold text-[var(--tf-text-primary)]">
                  Message for Each Parent
                </label>
                <div className="flex flex-wrap gap-1">
                  {['{{student}}', '{{guardian}}', '{{centre}}'].map((token) => (
                    <button
                      key={token}
                      type="button"
                      onClick={() => setStudentMessage((m) => `${m}${m.endsWith(' ') || !m ? '' : ' '}${token}`)}
                      className="rounded border border-[var(--tf-border-input)] bg-[var(--tf-bg-subtle)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--tf-navy-800)] hover:bg-white"
                    >
                      +{token}
                    </button>
                  ))}
                </div>
              </div>
              <textarea
                id="wa-student-msg"
                rows={4}
                required
                value={studentMessage}
                onChange={(e) => setStudentMessage(e.target.value)}
                className="w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs"
              />
            </div>

            <div className="flex flex-wrap items-center justify-end gap-2">
              <button
                type="submit"
                disabled={queueingStudents || selectedStudentIds.length === 0}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-navy-800)] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-navy-900)] disabled:opacity-50"
              >
                <ListPlus className="h-3.5 w-3.5" aria-hidden="true" />
                {queueingStudents ? 'Queueing…' : `1. Add to Queue (${selectedStudentIds.length})`}
              </button>
              <button
                type="button"
                onClick={() => void handleDispatchNow()}
                disabled={dispatching}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-60"
              >
                <Send className="h-3.5 w-3.5" aria-hidden="true" />
                {dispatching ? 'Sending…' : '2. Send Queue Now'}
              </button>
            </div>
          </div>
        </form>
      </section>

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

      <ChatbotToggleSection />
    </div>
  );
}

function ChatbotToggleSection() {
  const [open, setOpen] = useState(false);
  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between rounded-xl border border-slate-200 bg-white px-5 py-3.5">
        <div>
          <h2 className="text-sm font-semibold text-slate-900">
            Parent WhatsApp Chatbot &amp; Staff Handover Inbox
          </h2>
          <p className="text-xs text-slate-500">
            Simulate parent queries (Attendance, Fees, Homework, Study, Leave) and review staff handover requests.
          </p>
        </div>
        <button
          type="button"
          onClick={() => setOpen((v) => !v)}
          className="rounded-lg border border-slate-300 bg-white px-3.5 py-1.5 text-xs font-semibold text-slate-800 hover:bg-slate-50"
        >
          {open ? 'Hide Chatbot Console' : 'Open Chatbot Console'}
        </button>
      </div>
      {open && <ChatbotConsolePanel />}
    </div>
  );
}
