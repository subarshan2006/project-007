import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CalendarDays,
  CheckCircle2,
  CheckSquare,
  Edit3,
  History,
  Lock,
  RefreshCw,
  ShieldAlert,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { enqueueOfflineOperation, isOfflineNetworkError } from '../../shared/offline/offlineQueue';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, type ClassSessionDto, fetchBatches, fetchClassSessions } from '../batches/batchesApi';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type AttendanceStatus,
  type BatchAttendanceHistoryDto,
  type DailyAttendanceSummaryDto,
  type SessionAttendanceSheetDto,
  type StudentAttendanceHistoryDto,
  correctAttendanceRecord,
  fetchBatchAttendanceHistory,
  fetchDailyAttendanceSummary,
  fetchSessionAttendanceSheet,
  fetchStudentAttendanceHistory,
  finalizeSessionAttendance,
  saveAttendanceDraft,
} from './attendanceApi';

type AttendanceTab = 'register' | 'daily' | 'history';

const STATUS_OPTIONS: AttendanceStatus[] = ['PRESENT', 'ABSENT', 'LATE', 'LEAVE'];

function statusTone(status: AttendanceStatus | null | undefined): 'present' | 'absent' | 'late' | 'leave' | 'neutral' {
  if (status === 'PRESENT') return 'present';
  if (status === 'ABSENT') return 'absent';
  if (status === 'LATE') return 'late';
  if (status === 'LEAVE') return 'leave';
  return 'neutral';
}

function generateIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `att-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

export function AttendanceWorkspaceView({
  initialSessionId,
}: {
  initialSessionId?: string | null;
}) {
  const { hasPermission } = useAuth();
  const { mode } = useWorkspaceMode();
  const assignedScope = mode === 'tutor' || !hasPermission('BATCH_VIEW_ALL') ? 'ASSIGNED' : 'ALL';

  const [activeTab, setActiveTab] = useState<AttendanceTab>('register');
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Register state
  const [selectedDate, setSelectedDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [sessions, setSessions] = useState<ClassSessionDto[]>([]);
  const [selectedSessionId, setSelectedSessionId] = useState<string>(initialSessionId ?? '');
  const [sheet, setSheet] = useState<SessionAttendanceSheetDto | null>(null);
  const [loadingSheet, setLoadingSheet] = useState(false);

  const [draftMarks, setDraftMarks] = useState<
    Record<
      string,
      {
        status: AttendanceStatus | null;
        remarks: string;
        arrivalTime: string;
        departureTime: string;
        earlyDeparture: boolean;
        lateArrival: boolean;
      }
    >
  >({});
  const [studentSearch, setStudentSearch] = useState('');
  const [notifyArrivalDeparture, setNotifyArrivalDeparture] = useState(false);
  const [bulkConfirmArmed, setBulkConfirmArmed] = useState(false);
  const [finalizeKey, setFinalizeKey] = useState<string>(() => generateIdempotencyKey());
  const [submitting, setSubmitting] = useState(false);

  // Correction modal/inline state
  const [correctingRow, setCorrectingRow] = useState<{
    recordId: string;
    studentName: string;
    version: number;
    currentStatus: AttendanceStatus;
  } | null>(null);
  const [correctionStatus, setCorrectionStatus] = useState<AttendanceStatus>('PRESENT');
  const [correctionRemarks, setCorrectionRemarks] = useState('');
  const [correctionReason, setCorrectionReason] = useState('');

  // Daily Summary state
  const [dailyDate, setDailyDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [dailySummary, setDailySummary] = useState<DailyAttendanceSummaryDto | null>(null);

  // History state
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [students, setStudents] = useState<StudentDto[]>([]);
  const [historyMode, setHistoryMode] = useState<'batch' | 'student'>('batch');
  const [historyBatchId, setHistoryBatchId] = useState('');
  const [historyStudentId, setHistoryStudentId] = useState('');
  const [historyFrom, setHistoryFrom] = useState(() => {
    const d = new Date();
    d.setDate(d.getDate() - 30);
    return d.toISOString().slice(0, 10);
  });
  const [historyTo, setHistoryTo] = useState(() => new Date().toISOString().slice(0, 10));
  const [batchHistory, setBatchHistory] = useState<BatchAttendanceHistoryDto | null>(null);
  const [studentHistory, setStudentHistory] = useState<StudentAttendanceHistoryDto | null>(null);

  useEffect(() => {
    if (initialSessionId) {
      setSelectedSessionId(initialSessionId);
      setActiveTab('register');
    }
  }, [initialSessionId]);

  const loadSessionsForWindow = useCallback(async () => {
    try {
      const target = new Date(selectedDate);
      const from = new Date(target);
      from.setDate(from.getDate() - 3);
      const to = new Date(target);
      to.setDate(to.getDate() + 3);
      const list = await fetchClassSessions({
        fromDate: from.toISOString().slice(0, 10),
        toDate: to.toISOString().slice(0, 10),
        scope: assignedScope,
      });
      setSessions(list);
      if (!selectedSessionId && list.length > 0) {
        const todayMatch = list.find((s) => s.sessionDate === selectedDate) ?? list[0];
        setSelectedSessionId(todayMatch.id);
      }
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load class sessions.',
      });
    }
  }, [selectedDate, assignedScope, selectedSessionId]);

  const loadSheet = useCallback(async (sessionId: string) => {
    if (!sessionId) {
      setSheet(null);
      return;
    }
    setLoadingSheet(true);
    setBulkConfirmArmed(false);
    setCorrectingRow(null);
    try {
      const loaded = await fetchSessionAttendanceSheet(sessionId);
      setSheet(loaded);
      const nextMarks: Record<
        string,
        {
          status: AttendanceStatus | null;
          remarks: string;
          arrivalTime: string;
          departureTime: string;
          earlyDeparture: boolean;
          lateArrival: boolean;
        }
      > = {};
      for (const row of loaded.rows) {
        nextMarks[row.studentId] = {
          status: row.status ?? null,
          remarks: row.remarks ?? '',
          arrivalTime: row.arrivalTime ?? '',
          departureTime: row.departureTime ?? '',
          earlyDeparture: Boolean(row.earlyDeparture),
          lateArrival: Boolean(row.lateArrival),
        };
      }
      setDraftMarks(nextMarks);
      setFinalizeKey(generateIdempotencyKey());
    } catch (err) {
      setSheet(null);
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to load session attendance sheet.',
      });
    } finally {
      setLoadingSheet(false);
    }
  }, []);

  const loadDailySummary = useCallback(async () => {
    try {
      const summary = await fetchDailyAttendanceSummary(dailyDate);
      setDailySummary(summary);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to load daily summary.',
      });
    }
  }, [dailyDate]);

  const loadHistoryLookups = useCallback(async () => {
    try {
      const [batchPage, studentPage] = await Promise.all([
        fetchBatches({ scope: assignedScope, page: 0, size: 50 }),
        fetchStudents({ scope: assignedScope, page: 0, size: 50 }),
      ]);
      setBatches(batchPage.items);
      setStudents(studentPage.items);
      if (!historyBatchId && batchPage.items.length > 0) {
        setHistoryBatchId(batchPage.items[0].id);
      }
      if (!historyStudentId && studentPage.items.length > 0) {
        setHistoryStudentId(studentPage.items[0].id);
      }
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load history filters.',
      });
    }
  }, [assignedScope, historyBatchId, historyStudentId]);

  useEffect(() => {
    void loadSessionsForWindow();
  }, [loadSessionsForWindow]);

  useEffect(() => {
    if (selectedSessionId && activeTab === 'register') {
      void loadSheet(selectedSessionId);
    }
  }, [selectedSessionId, activeTab, loadSheet]);

  useEffect(() => {
    if (activeTab === 'daily') {
      void loadDailySummary();
    } else if (activeTab === 'history') {
      void loadHistoryLookups();
    }
  }, [activeTab, loadDailySummary, loadHistoryLookups]);

  useEffect(() => {
    if (activeTab !== 'history') return;
    if (historyMode === 'batch' && historyBatchId) {
      void fetchBatchAttendanceHistory(historyBatchId, historyFrom, historyTo)
        .then(setBatchHistory)
        .catch((err) => setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'History failed.' }));
    } else if (historyMode === 'student' && historyStudentId) {
      void fetchStudentAttendanceHistory(historyStudentId, historyFrom, historyTo)
        .then(setStudentHistory)
        .catch((err) => setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'History failed.' }));
    }
  }, [activeTab, historyMode, historyBatchId, historyStudentId, historyFrom, historyTo]);

  const emptyMark = {
    status: null as AttendanceStatus | null,
    remarks: '',
    arrivalTime: '',
    departureTime: '',
    earlyDeparture: false,
    lateArrival: false,
  };

  const updateStudentMark = (studentId: string, status: AttendanceStatus) => {
    setDraftMarks((prev) => ({
      ...prev,
      [studentId]: {
        ...(prev[studentId] ?? emptyMark),
        status,
        lateArrival: status === 'LATE' ? true : (prev[studentId]?.lateArrival ?? false),
      },
    }));
    setFinalizeKey(generateIdempotencyKey());
  };

  const updateStudentRemarks = (studentId: string, remarks: string) => {
    setDraftMarks((prev) => ({
      ...prev,
      [studentId]: { ...(prev[studentId] ?? emptyMark), remarks },
    }));
    setFinalizeKey(generateIdempotencyKey());
  };

  const updateStudentTiming = (
    studentId: string,
    patch: Partial<{
      arrivalTime: string;
      departureTime: string;
      earlyDeparture: boolean;
      lateArrival: boolean;
    }>
  ) => {
    setDraftMarks((prev) => ({
      ...prev,
      [studentId]: { ...(prev[studentId] ?? emptyMark), ...patch },
    }));
    setFinalizeKey(generateIdempotencyKey());
  };

  const handleConfirmBulkPresent = () => {
    if (!sheet) return;
    setDraftMarks((prev) => {
      const updated = { ...prev };
      for (const row of sheet.rows) {
        updated[row.studentId] = {
          ...(prev[row.studentId] ?? emptyMark),
          status: 'PRESENT',
        };
      }
      return updated;
    });
    setBulkConfirmArmed(false);
    setFinalizeKey(generateIdempotencyKey());
    setBanner({
      tone: 'present',
      text: `Marked all ${sheet.rows.length} eligible student(s) as PRESENT locally. Review overrides, then Save Draft or Finalize.`,
    });
  };

  const buildSubmittedEntries = () => {
    if (!sheet) return [];
    return sheet.rows
      .filter((row) => draftMarks[row.studentId]?.status != null)
      .map((row) => {
        const m = draftMarks[row.studentId]!;
        return {
          studentId: row.studentId,
          status: m.status!,
          remarks: m.remarks.trim() || undefined,
          arrivalTime: m.arrivalTime.trim() || undefined,
          departureTime: m.departureTime.trim() || undefined,
          earlyDeparture: m.earlyDeparture,
          lateArrival: m.lateArrival,
          notifyArrivalDeparture,
        };
      });
  };

  const handleSaveDraft = async () => {
    if (!sheet) return;
    setSubmitting(true);
    setBanner(null);
    const entries = buildSubmittedEntries();
    try {
      const res = await saveAttendanceDraft(sheet.session.id, {
        expectedVersion: sheet.attendanceVersion,
        entries,
      });
      setSheet(res.sheet);
      setBanner({
        tone: 'present',
        text: `Draft saved (${res.totalProcessed} marked). No parent alerts queued until finalization.`,
      });
    } catch (err) {
      if (isOfflineNetworkError(err)) {
        await enqueueOfflineOperation({
          dedupKey: `attendance:${sheet.session.id}`,
          operationType: 'ATTENDANCE_BULK',
          label: `Attendance draft (${sheet.session.batchName} • ${sheet.session.sessionDate})`,
          endpoint: `/api/v1/attendance/sessions/${encodeURIComponent(sheet.session.id)}/draft`,
          method: 'POST',
          payload: { expectedVersion: sheet.attendanceVersion, entries },
        });
        setBanner({
          tone: 'present',
          text: `Offline mode: saved ${entries.length} attendance mark(s) locally. They will sync automatically when online.`,
        });
      } else {
        setBanner({
          tone: 'absent',
          text: err instanceof ApiError ? err.message : 'Unable to save draft attendance.',
        });
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleFinalize = async () => {
    if (!sheet) return;
    const entries = buildSubmittedEntries();
    if (entries.length < sheet.rows.length) {
      setBanner({
        tone: 'absent',
        text: 'Select Present, Absent, Late, or Leave for every eligible student before finalizing.',
      });
      return;
    }
    setSubmitting(true);
    setBanner(null);
    try {
      const res = await finalizeSessionAttendance(
        sheet.session.id,
        {
          expectedVersion: sheet.attendanceVersion,
          entries,
        },
        finalizeKey
      );
      setSheet(res.sheet);
      setBanner({
        tone: 'present',
        text: `Attendance finalized (${res.presentCount} Present, ${res.absentCount} Absent, ${res.lateCount} Late, ${res.leaveCount} Leave). Queued ${res.absentOutboxEventsQueued} absent outbox notification event(s).`,
      });
      await loadSessionsForWindow();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to finalize attendance.',
      });
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmitCorrection = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!correctingRow || !sheet) return;
    setSubmitting(true);
    setBanner(null);
    try {
      const res = await correctAttendanceRecord(correctingRow.recordId, {
        expectedVersion: correctingRow.version,
        newStatus: correctionStatus,
        remarks: correctionRemarks || undefined,
        reason: correctionReason,
      });
      setCorrectingRow(null);
      setCorrectionReason('');
      setCorrectionRemarks('');
      setBanner({
        tone: 'present',
        text: `Corrected ${res.correction.studentName}: ${res.correction.oldStatus} → ${res.correction.newStatus}.${
          res.alertSuperseded ? ' Prior queued absent alert superseded.' : ''
        }`,
      });
      await loadSheet(sheet.session.id);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to record attendance correction.',
      });
    } finally {
      setSubmitting(false);
    }
  };

  const sessionCancelled =
    sheet?.session.status === 'CANCELLED' || sheet?.session.status === 'RESCHEDULED';

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">Attendance Management</h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Session-based roster marking, bulk safeguards, transactional finalization, outbox absent triggers, and audited corrections.
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          {(
            [
              { id: 'register', label: 'Session Register' },
              { id: 'daily', label: 'Daily Summary' },
              { id: 'history', label: 'Batch & Student History' },
            ] as const
          ).map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setActiveTab(t.id)}
              className={`rounded-lg px-3.5 py-2 text-xs font-semibold ${
                activeTab === t.id
                  ? 'bg-[var(--tf-mode-primary)] text-white'
                  : 'border border-[var(--tf-border-input)] bg-white text-[var(--tf-text-primary)]'
              }`}
            >
              {t.label}
            </button>
          ))}
        </div>
      </div>

      {banner && (
        <div
          role="alert"
          className={`flex items-start gap-2 rounded-lg border p-3 text-sm ${
            banner.tone === 'present'
              ? 'border-[#86EFAC] bg-[#DCFCE7] text-[#166534]'
              : 'border-[#FCA5A5] bg-[#FEE2E2] text-[#991B1B]'
          }`}
        >
          {banner.tone === 'present' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          ) : (
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          )}
          <span>{banner.text}</span>
        </div>
      )}

      {/* TAB 1: SESSION REGISTER */}
      {activeTab === 'register' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 grid gap-4 sm:grid-cols-3 items-end">
            <div>
              <label htmlFor="att-date" className="block text-xs font-semibold">Target Date</label>
              <input
                id="att-date"
                type="date"
                value={selectedDate}
                onChange={(e) => setSelectedDate(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
            </div>

            <div className="sm:col-span-2 flex gap-2 items-end">
              <div className="flex-1">
                <label htmlFor="att-session" className="block text-xs font-semibold">Class Session</label>
                <select
                  id="att-session"
                  value={selectedSessionId}
                  onChange={(e) => setSelectedSessionId(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                >
                  <option value="">Select a scheduled class session…</option>
                  {sessions.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.sessionDate} • {s.batchName} ({s.status}
                      {s.attendanceFinalized ? ' • Finalized' : s.hasAttendance ? ' • Draft' : ''})
                    </option>
                  ))}
                </select>
              </div>
              <button
                type="button"
                onClick={() => void loadSessionsForWindow()}
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-xs font-semibold"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${loadingSheet ? 'animate-spin' : ''}`} aria-hidden="true" />
                Reload
              </button>
            </div>
          </div>

          {sheet ? (
            <div className="space-y-4">
              {/* Session Header Strip */}
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 flex flex-wrap items-center justify-between gap-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-lg font-bold text-[var(--tf-navy-900)]">{sheet.session.batchName}</h2>
                    <StatusBadge tone={sheet.finalized ? 'finalized' : sessionCancelled ? 'absent' : 'present'}>
                      {sheet.finalized ? 'FINALIZED' : sessionCancelled ? sheet.session.status : sheet.session.hasAttendance ? 'DRAFT SAVED' : 'PENDING MARKING'}
                    </StatusBadge>
                    <span className="font-mono text-xs text-[var(--tf-text-secondary)]">v{sheet.attendanceVersion}</span>
                  </div>
                  <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                    Date: <span className="font-mono">{sheet.session.sessionDate}</span> • Tutor:{' '}
                    {sheet.session.tutorName || 'Unassigned'} • Policy: Late={sheet.attendanceLatePolicy}, Leave={sheet.attendanceLeavePolicy}
                  </p>
                  {sheet.finalized && (
                    <p className="mt-1 text-xs font-semibold text-[#1E40AF]">
                      Finalized at {sheet.finalizedAt} • Absent Outbox Events Queued: {sheet.absentOutboxQueuedCount}
                    </p>
                  )}
                </div>

                {sheet.canMark && (
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      disabled={submitting || sheet.rows.length === 0}
                      onClick={() => setBulkConfirmArmed(true)}
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)] disabled:opacity-50"
                    >
                      Mark All Present
                    </button>
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={() => void handleSaveDraft()}
                      className="rounded-lg border border-[var(--tf-mode-primary)] bg-white px-3.5 py-2 text-xs font-semibold text-[var(--tf-mode-primary)] hover:bg-[var(--tf-mode-tint)] disabled:opacity-50"
                    >
                      Save Draft
                    </button>
                    <button
                      type="button"
                      disabled={submitting}
                      onClick={() => void handleFinalize()}
                      className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-50"
                    >
                      <CheckSquare className="h-3.5 w-3.5" aria-hidden="true" />
                      {sheet.rows.length === 0 ? 'Finalize Empty Session' : 'Finalize Attendance'}
                    </button>
                  </div>
                )}
              </div>

              {sessionCancelled && (
                <div className="rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] p-4 flex items-center gap-2 text-sm text-[#991B1B]">
                  <Lock className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span>
                    Attendance is locked because this session is marked <strong>{sheet.session.status}</strong>.
                  </span>
                </div>
              )}

              {bulkConfirmArmed && (
                <div className="rounded-lg border border-[#FCD34D] bg-[#FFFBEB] p-4 flex flex-wrap items-center justify-between gap-3 text-sm text-[#92400E]">
                  <div className="flex items-center gap-2">
                    <ShieldAlert className="h-4 w-4 shrink-0" aria-hidden="true" />
                    <span>
                      Apply <strong>PRESENT</strong> to all {sheet.rows.length} eligible student(s)? You can still override individual exceptions before saving.
                    </span>
                  </div>
                  <div className="flex gap-2">
                    <button
                      type="button"
                      onClick={() => setBulkConfirmArmed(false)}
                      className="rounded-lg border border-[#FCD34D] bg-white px-3 py-1.5 text-xs font-semibold text-[#92400E]"
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      onClick={handleConfirmBulkPresent}
                      className="rounded-lg bg-[#D97706] px-3 py-1.5 text-xs font-semibold text-white"
                    >
                      Confirm Bulk Present
                    </button>
                  </div>
                </div>
              )}

              {/* Search & Arrival/Departure Notification Bar */}
              {sheet.rows.length > 0 && (
                <div className="rounded-xl border border-[#E2E8F0] bg-white px-4 py-3 flex flex-wrap items-center justify-between gap-3">
                  <input
                    type="search"
                    value={studentSearch}
                    onChange={(e) => setStudentSearch(e.target.value)}
                    placeholder="Search student in roster…"
                    aria-label="Search student in attendance sheet"
                    className="w-full sm:w-64 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-3 py-1.5 text-xs text-[#0F172A] focus:border-[#4F46E5] focus:bg-white focus:outline-none"
                  />
                  {sheet.canMark && (
                    <label className="inline-flex items-center gap-2 text-xs font-medium text-[#0F172A]">
                      <input
                        type="checkbox"
                        checked={notifyArrivalDeparture}
                        onChange={(e) => setNotifyArrivalDeparture(e.target.checked)}
                      />
                      Send optional Arrival/Departure WhatsApp updates
                    </label>
                  )}
                </div>
              )}

              {/* Eligible Roster Rows */}
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
                {sheet.rows.length === 0 ? (
                  <div className="p-6 text-sm text-[var(--tf-text-muted)]">
                    No students are enrolled &amp; eligible on <span className="font-mono">{sheet.session.sessionDate}</span>. You can finalize this empty session cleanly if no students were scheduled.
                  </div>
                ) : (
                  <div className="divide-y divide-[var(--tf-border-subtle)]">
                    {sheet.rows
                      .filter((row) => {
                        const q = studentSearch.trim().toLowerCase();
                        if (!q) return true;
                        return (
                          row.fullName.toLowerCase().includes(q) ||
                          row.admissionNumber.toLowerCase().includes(q)
                        );
                      })
                      .map((row) => {
                      const mark = draftMarks[row.studentId] ?? emptyMark;
                      return (
                        <div key={row.studentId} className="p-4 flex flex-wrap items-center justify-between gap-3">
                          <div>
                            <div className="flex items-center gap-2">
                              <span className="font-semibold text-[var(--tf-text-primary)]">{row.fullName}</span>
                              <span className="font-mono text-xs text-[var(--tf-text-secondary)]">#{row.admissionNumber}</span>
                              <StatusBadge tone={statusTone(sheet.finalized ? row.status : mark.status)}>
                                {(sheet.finalized ? row.status : mark.status) ?? 'UNMARKED'}
                              </StatusBadge>
                            </div>
                            <div className="text-xs text-[var(--tf-text-muted)]">
                              {row.grade} • Eligible from {row.enrolledFrom}
                              {row.enrolledTo ? ` to ${row.enrolledTo}` : ''}
                              {(row.arrivalTime || row.departureTime) && (
                                <span className="ml-2 font-mono text-[#4F46E5]">
                                  {row.arrivalTime ? `In ${row.arrivalTime}` : ''}
                                  {row.arrivalTime && row.departureTime ? ' • ' : ''}
                                  {row.departureTime ? `Out ${row.departureTime}` : ''}
                                </span>
                              )}
                            </div>
                          </div>

                          {sheet.canMark ? (
                            <div className="flex flex-wrap items-center gap-2">
                              <div role="group" aria-label={`Status for ${row.fullName}`} className="inline-flex rounded-lg border border-[var(--tf-border-input)] p-0.5 bg-[var(--tf-bg-subtle)]">
                                {STATUS_OPTIONS.map((st) => {
                                  const selected = mark.status === st;
                                  return (
                                    <button
                                      key={st}
                                      type="button"
                                      aria-pressed={selected}
                                      onClick={() => updateStudentMark(row.studentId, st)}
                                      className={`rounded-md px-2.5 py-1.5 text-xs font-semibold transition-colors ${
                                        selected
                                          ? 'bg-[var(--tf-mode-primary)] text-white'
                                          : 'text-[var(--tf-text-secondary)] hover:text-[var(--tf-text-primary)]'
                                      }`}
                                    >
                                      {st}
                                    </button>
                                  );
                                })}
                              </div>
                              <input
                                type="time"
                                aria-label={`Arrival time for ${row.fullName}`}
                                title="Arrival time"
                                value={mark.arrivalTime}
                                onChange={(e) => updateStudentTiming(row.studentId, { arrivalTime: e.target.value })}
                                className="rounded-lg border border-[var(--tf-border-input)] px-2 py-1 text-xs font-mono"
                              />
                              <input
                                type="time"
                                aria-label={`Departure time for ${row.fullName}`}
                                title="Departure time"
                                value={mark.departureTime}
                                onChange={(e) => updateStudentTiming(row.studentId, { departureTime: e.target.value })}
                                className="rounded-lg border border-[var(--tf-border-input)] px-2 py-1 text-xs font-mono"
                              />
                              <label className="inline-flex items-center gap-1 text-[11px] font-medium text-[#64748B]">
                                <input
                                  type="checkbox"
                                  checked={mark.earlyDeparture}
                                  onChange={(e) => updateStudentTiming(row.studentId, { earlyDeparture: e.target.checked })}
                                />
                                Early Dep.
                              </label>
                              <input
                                type="text"
                                aria-label={`Remarks for ${row.fullName}`}
                                placeholder="Remarks…"
                                value={mark.remarks}
                                onChange={(e) => updateStudentRemarks(row.studentId, e.target.value)}
                                className="w-36 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1 text-xs"
                              />
                            </div>
                          ) : (
                            <div className="flex items-center gap-3">
                              {row.remarks && (
                                <span className="text-xs italic text-[var(--tf-text-secondary)]">&ldquo;{row.remarks}&rdquo;</span>
                              )}
                              {sheet.canCorrect && row.recordId && row.status && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    setCorrectingRow({
                                      recordId: row.recordId!,
                                      studentName: row.fullName,
                                      version: row.version ?? 0,
                                      currentStatus: row.status!,
                                    });
                                    setCorrectionStatus(row.status!);
                                    setCorrectionRemarks(row.remarks ?? '');
                                    setCorrectionReason('');
                                  }}
                                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                                >
                                  <Edit3 className="h-3 w-3" aria-hidden="true" />
                                  Correct Record
                                </button>
                              )}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>

              {/* Correction Form */}
              {correctingRow && (
                <form
                  onSubmit={handleSubmitCorrection}
                  className="rounded-xl border border-[#93C5FD] bg-[var(--tf-blue-50)] p-5 space-y-3"
                >
                  <div className="flex items-center justify-between">
                    <h3 className="text-sm font-bold text-[var(--tf-navy-900)]">
                      Audited Correction — {correctingRow.studentName} (Current: {correctingRow.currentStatus})
                    </h3>
                    <button
                      type="button"
                      onClick={() => setCorrectingRow(null)}
                      className="text-xs font-semibold text-[var(--tf-text-secondary)]"
                    >
                      Cancel
                    </button>
                  </div>
                  <div className="grid gap-3 sm:grid-cols-3">
                    <div>
                      <label htmlFor="corr-status" className="block text-xs font-semibold">New Status</label>
                      <select
                        id="corr-status"
                        value={correctionStatus}
                        onChange={(e) => setCorrectionStatus(e.target.value as AttendanceStatus)}
                        className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                      >
                        {STATUS_OPTIONS.map((st) => (
                          <option key={st} value={st}>{st}</option>
                        ))}
                      </select>
                    </div>
                    <div>
                      <label htmlFor="corr-remarks" className="block text-xs font-semibold">Updated Remarks</label>
                      <input
                        id="corr-remarks"
                        type="text"
                        value={correctionRemarks}
                        onChange={(e) => setCorrectionRemarks(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                      />
                    </div>
                    <div>
                      <label htmlFor="corr-reason" className="block text-xs font-semibold">Audit Reason *</label>
                      <input
                        id="corr-reason"
                        type="text"
                        required
                        minLength={3}
                        placeholder="e.g. Parent submitted medical note"
                        value={correctionReason}
                        onChange={(e) => setCorrectionReason(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                      />
                    </div>
                  </div>
                  <div className="flex justify-end">
                    <button
                      type="submit"
                      disabled={submitting}
                      className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white"
                    >
                      Save Audited Correction
                    </button>
                  </div>
                </form>
              )}

              {/* Corrections Trail */}
              {sheet.corrections.length > 0 && (
                <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
                  <h3 className="flex items-center gap-1.5 text-sm font-bold text-[var(--tf-navy-900)]">
                    <History className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
                    Correction Audit Trail ({sheet.corrections.length})
                  </h3>
                  <div className="divide-y divide-[var(--tf-border-subtle)] text-xs">
                    {sheet.corrections.map((c) => (
                      <div key={c.id} className="py-2 flex flex-wrap items-center justify-between gap-2">
                        <div>
                          <span className="font-semibold text-[var(--tf-text-primary)]">{c.studentName}</span>{' '}
                          <span className="font-mono">{c.oldStatus} → {c.newStatus}</span> •{' '}
                          <span>Reason: {c.reason}</span>
                        </div>
                        <div className="flex items-center gap-2">
                          {c.alertSuperseded && <StatusBadge tone="late">ALERT SUPERSEDED</StatusBadge>}
                          <span className="font-mono text-[var(--tf-text-muted)]">{c.correctedAt}</span>
                        </div>
                      </div>
                    ))}
                  </div>
                </section>
              )}
            </div>
          ) : (
            <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 text-sm text-[var(--tf-text-muted)]">
              Select a class session above to view eligible students and record attendance.
            </div>
          )}
        </div>
      )}

      {/* TAB 2: DAILY SUMMARY */}
      {activeTab === 'daily' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <label htmlFor="daily-date" className="text-xs font-semibold">Date:</label>
              <input
                id="daily-date"
                type="date"
                value={dailyDate}
                onChange={(e) => setDailyDate(e.target.value)}
                className="rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-sm"
              />
            </div>
            {dailySummary && (
              <div className="flex flex-wrap gap-2 text-xs font-semibold">
                <StatusBadge tone="neutral">Total: {dailySummary.totalSessions}</StatusBadge>
                <StatusBadge tone="finalized">Finalized: {dailySummary.finalizedSessions}</StatusBadge>
                <StatusBadge tone="late">Draft: {dailySummary.draftSessions}</StatusBadge>
                <StatusBadge tone="absent">Missing: {dailySummary.pendingSessions}</StatusBadge>
              </div>
            )}
          </div>

          <div className="grid gap-3">
            {dailySummary?.sessions.map((row) => (
              <div key={row.session.id} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2">
                    <span className="font-bold text-[var(--tf-navy-900)]">{row.session.batchName}</span>
                    {row.missingAttendance && <StatusBadge tone="absent">MISSING ATTENDANCE</StatusBadge>}
                    {row.session.attendanceFinalized && <StatusBadge tone="finalized">FINALIZED</StatusBadge>}
                  </div>
                  <div className="text-xs text-[var(--tf-text-secondary)]">
                    Eligible: {row.eligibleCount} • P: {row.presentCount} • A: {row.absentCount} • L: {row.lateCount} • Leave: {row.leaveCount}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    setSelectedDate(row.session.sessionDate);
                    setSelectedSessionId(row.session.id);
                    setActiveTab('register');
                  }}
                  className="rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold hover:bg-[var(--tf-bg-subtle)]"
                >
                  Open Register
                </button>
              </div>
            ))}
            {dailySummary && dailySummary.sessions.length === 0 && (
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 text-sm text-[var(--tf-text-muted)]">
                No sessions scheduled on {dailySummary.date}.
              </div>
            )}
          </div>
        </div>
      )}

      {/* TAB 3: HISTORY & SUMMARIES */}
      {activeTab === 'history' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-end gap-3">
            <div>
              <span className="block text-xs font-semibold mb-1">View By</span>
              <div className="inline-flex rounded-lg border border-[var(--tf-border-input)] p-0.5">
                <button
                  type="button"
                  onClick={() => setHistoryMode('batch')}
                  className={`rounded-md px-3 py-1 text-xs font-semibold ${
                    historyMode === 'batch' ? 'bg-[var(--tf-navy-900)] text-white' : ''
                  }`}
                >
                  Batch
                </button>
                <button
                  type="button"
                  onClick={() => setHistoryMode('student')}
                  className={`rounded-md px-3 py-1 text-xs font-semibold ${
                    historyMode === 'student' ? 'bg-[var(--tf-navy-900)] text-white' : ''
                  }`}
                >
                  Student
                </button>
              </div>
            </div>

            {historyMode === 'batch' ? (
              <div className="min-w-[200px] flex-1">
                <label htmlFor="hist-batch" className="block text-xs font-semibold">Batch</label>
                <select
                  id="hist-batch"
                  value={historyBatchId}
                  onChange={(e) => setHistoryBatchId(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                >
                  {batches.map((b) => (
                    <option key={b.id} value={b.id}>{b.name} ({b.grade})</option>
                  ))}
                </select>
              </div>
            ) : (
              <div className="min-w-[200px] flex-1">
                <label htmlFor="hist-student" className="block text-xs font-semibold">Student</label>
                <select
                  id="hist-student"
                  value={historyStudentId}
                  onChange={(e) => setHistoryStudentId(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                >
                  {students.map((s) => (
                    <option key={s.id} value={s.id}>{s.fullName} (#{s.admissionNumber})</option>
                  ))}
                </select>
              </div>
            )}

            <div>
              <label htmlFor="hist-from" className="block text-xs font-semibold">From</label>
              <input id="hist-from" type="date" value={historyFrom} onChange={(e) => setHistoryFrom(e.target.value)} className="mt-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1.5 text-sm" />
            </div>
            <div>
              <label htmlFor="hist-to" className="block text-xs font-semibold">To</label>
              <input id="hist-to" type="date" value={historyTo} onChange={(e) => setHistoryTo(e.target.value)} className="mt-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1.5 text-sm" />
            </div>
          </div>

          {historyMode === 'batch' && batchHistory && (
            <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                  {batchHistory.batch.name} — Attendance Rate: {batchHistory.summary.attendancePercentage}%
                </h2>
                <span className="text-xs text-[var(--tf-text-secondary)]">
                  Total {batchHistory.summary.totalMarked} marks • Present {batchHistory.summary.presentCount} • Absent {batchHistory.summary.absentCount} • Late {batchHistory.summary.lateCount} • Leave {batchHistory.summary.leaveCount}
                </span>
              </div>
              <div className="space-y-2 text-xs">
                {batchHistory.sessions.map((s) => (
                  <div key={s.session.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3">
                    <span className="font-mono">{s.session.sessionDate} ({s.session.status})</span>
                    <span>
                      P: {s.presentCount} • A: {s.absentCount} • L: {s.lateCount} • Leave: {s.leaveCount}
                    </span>
                  </div>
                ))}
              </div>
            </div>
          )}

          {historyMode === 'student' && studentHistory && (
            <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                  {studentHistory.studentName} — Attendance Rate: {studentHistory.summary.attendancePercentage}%
                </h2>
                <span className="text-xs text-[var(--tf-text-secondary)]">
                  Policy: {studentHistory.summary.attendanceLatePolicy} / {studentHistory.summary.attendanceLeavePolicy}
                </span>
              </div>
              <div className="space-y-2 text-xs">
                {studentHistory.records.map((r) => (
                  <div key={r.recordId} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3">
                    <div>
                      <span className="font-semibold text-[var(--tf-text-primary)]">{r.batchName}</span>{' '}
                      <span className="font-mono text-[var(--tf-text-secondary)]">({r.sessionDate})</span>
                    </div>
                    <StatusBadge tone={statusTone(r.status)}>{r.status}</StatusBadge>
                  </div>
                ))}
                {studentHistory.records.length === 0 && (
                  <p className="text-sm text-[var(--tf-text-muted)]">
                    <CalendarDays className="inline h-4 w-4 mr-1" aria-hidden="true" />
                    No attendance records in this date range.
                  </p>
                )}
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
