import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  ArrowRightLeft,
  CalendarDays,
  CheckCircle2,
  Clock,
  Plus,
  RefreshCw,
  Users,
  XCircle,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type BatchDto,
  type ClassSessionDto,
  type DayOfWeek,
  type EnrollmentDto,
  type ScheduleDto,
  activateBatch,
  cancelClassSession,
  createBatchSchedule,
  createOneOffSession,
  deactivateBatch,
  enrollStudentInBatch,
  fetchBatch,
  fetchBatchEnrollments,
  fetchBatchSchedules,
  fetchClassSessions,
  generateBatchSessions,
  rescheduleClassSession,
  transferStudentBetweenBatches,
  withdrawStudentFromBatch,
} from './batchesApi';

type DetailTab = 'enrollments' | 'timetable' | 'sessions';

const DAYS_OF_WEEK: DayOfWeek[] = [
  'MONDAY',
  'TUESDAY',
  'WEDNESDAY',
  'THURSDAY',
  'FRIDAY',
  'SATURDAY',
  'SUNDAY',
];

function sessionTone(status: string) {
  if (status === 'SCHEDULED' || status === 'COMPLETED') return 'present';
  if (status === 'RESCHEDULED') return 'late';
  return 'absent';
}

export function BatchDetailPanel({
  batchId,
  allBatches,
  onBack,
  onChanged,
}: {
  batchId: string;
  allBatches: BatchDto[];
  onBack: () => void;
  onChanged: () => void;
}) {
  const { hasPermission } = useAuth();
  const canManageBatches = hasPermission('BATCH_MANAGE');
  const [batch, setBatch] = useState<BatchDto | null>(null);
  const [enrollments, setEnrollments] = useState<EnrollmentDto[]>([]);
  const [schedules, setSchedules] = useState<ScheduleDto[]>([]);
  const [sessions, setSessions] = useState<ClassSessionDto[]>([]);
  const [activeStudents, setActiveStudents] = useState<StudentDto[]>([]);
  const [activeTab, setActiveTab] = useState<DetailTab>('enrollments');
  const [loading, setLoading] = useState(true);
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Enroll state
  const [selectedStudentId, setSelectedStudentId] = useState('');
  const [enrolledFrom, setEnrolledFrom] = useState(() => new Date().toISOString().slice(0, 10));

  // Transfer state
  const [transferStudentId, setTransferStudentId] = useState<string | null>(null);
  const [targetBatchId, setTargetBatchId] = useState('');
  const [transferDate, setTransferDate] = useState(() => new Date().toISOString().slice(0, 10));

  // Schedule form
  const [dayOfWeek, setDayOfWeek] = useState<DayOfWeek>('MONDAY');
  const [startTime, setStartTime] = useState('17:00');
  const [endTime, setEndTime] = useState('18:30');
  const [spansNextDay, setSpansNextDay] = useState(false);
  const [scheduleRoom, setScheduleRoom] = useState('');

  // Generate sessions range
  const [genFrom, setGenFrom] = useState(() => new Date().toISOString().slice(0, 10));
  const [genTo, setGenTo] = useState(() => {
    const d = new Date();
    d.setDate(d.getDate() + 28);
    return d.toISOString().slice(0, 10);
  });

  // One-off session form
  const [oneOffDate, setOneOffDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [oneOffStart, setOneOffStart] = useState('10:00');
  const [oneOffEnd, setOneOffEnd] = useState('11:30');
  const [oneOffRoom, setOneOffRoom] = useState('');

  // Reschedule session
  const [rescheduleTargetId, setRescheduleTargetId] = useState<string | null>(null);
  const [rescheduleDate, setRescheduleDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [rescheduleStart, setRescheduleStart] = useState('16:00');
  const [rescheduleEnd, setRescheduleEnd] = useState('17:30');

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const fromRange = new Date();
      fromRange.setDate(fromRange.getDate() - 7);
      const toRange = new Date();
      toRange.setDate(toRange.getDate() + 45);

      const [b, enr, sched, sess, studPage] = await Promise.all([
        fetchBatch(batchId),
        fetchBatchEnrollments(batchId),
        fetchBatchSchedules(batchId),
        fetchClassSessions({
          batchId,
          fromDate: fromRange.toISOString().slice(0, 10),
          toDate: toRange.toISOString().slice(0, 10),
        }),
        canManageBatches
          ? fetchStudents({ status: 'ACTIVE', page: 0, size: 100 })
          : Promise.resolve({
              items: [],
              page: 0,
              size: 100,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
              hasPrevious: false,
            }),
      ]);
      setBatch(b);
      setEnrollments(enr);
      setSchedules(sched);
      setSessions(sess);
      setActiveStudents(studPage.items);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load batch details.',
      });
    } finally {
      setLoading(false);
    }
  }, [batchId, canManageBatches]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleError = (err: unknown, fallback: string) => {
    setBanner({
      tone: 'absent',
      text: err instanceof ApiError ? err.message : fallback,
    });
  };

  const handleToggleActive = async () => {
    if (!batch) return;
    setBanner(null);
    try {
      if (batch.status === 'ACTIVE') {
        await deactivateBatch(batchId);
        setBanner({ tone: 'present', text: 'Batch deactivated.' });
      } else {
        await activateBatch(batchId);
        setBanner({ tone: 'present', text: 'Batch activated.' });
      }
      await loadAll();
      onChanged();
    } catch (err) {
      handleError(err, 'Failed to change batch status.');
    }
  };

  const handleEnroll = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      await enrollStudentInBatch(batchId, {
        studentId: selectedStudentId,
        enrolledFrom,
      });
      setSelectedStudentId('');
      setBanner({ tone: 'present', text: 'Student enrolled in batch.' });
      await loadAll();
      onChanged();
    } catch (err) {
      handleError(err, 'Failed to enroll student.');
    }
  };

  const handleTransfer = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!transferStudentId || !targetBatchId) return;
    setBanner(null);
    try {
      await transferStudentBetweenBatches(batchId, transferStudentId, {
        targetBatchId,
        effectiveDate: transferDate,
      });
      setTransferStudentId(null);
      setBanner({ tone: 'present', text: `Student transferred effective ${transferDate}.` });
      await loadAll();
      onChanged();
    } catch (err) {
      handleError(err, 'Batch transfer failed.');
    }
  };

  const handleWithdraw = async (studentId: string) => {
    setBanner(null);
    try {
      await withdrawStudentFromBatch(batchId, studentId);
      setBanner({ tone: 'present', text: 'Student withdrawn from batch.' });
      await loadAll();
      onChanged();
    } catch (err) {
      handleError(err, 'Withdrawal failed.');
    }
  };

  const handleAddSchedule = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      await createBatchSchedule(batchId, {
        dayOfWeek,
        startTime,
        endTime,
        spansNextDay,
        room: scheduleRoom || undefined,
      });
      setScheduleRoom('');
      setBanner({ tone: 'present', text: 'Recurring schedule slot added.' });
      await loadAll();
    } catch (err) {
      handleError(err, 'Could not add schedule slot.');
    }
  };

  const handleGenerateSessions = async () => {
    setBanner(null);
    try {
      const res = await generateBatchSessions(batchId, genFrom, genTo);
      setBanner({
        tone: 'present',
        text: `Generated ${res.createdCount} sessions (${res.alreadyExistingCount} existing, ${res.skippedHolidayCount} skipped for holidays).`,
      });
      await loadAll();
    } catch (err) {
      handleError(err, 'Failed to generate sessions.');
    }
  };

  const handleCreateOneOff = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      await createOneOffSession(batchId, {
        sessionDate: oneOffDate,
        startTime: oneOffStart,
        endTime: oneOffEnd,
        room: oneOffRoom || undefined,
      });
      setOneOffRoom('');
      setBanner({ tone: 'present', text: 'One-off class session scheduled.' });
      await loadAll();
    } catch (err) {
      handleError(err, 'Could not create one-off session.');
    }
  };

  const handleCancelSession = async (sessionId: string) => {
    setBanner(null);
    try {
      await cancelClassSession(sessionId, 'Cancelled by centre admin');
      setBanner({ tone: 'present', text: 'Session cancelled.' });
      await loadAll();
    } catch (err) {
      handleError(err, 'Could not cancel session.');
    }
  };

  const handleReschedule = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!rescheduleTargetId) return;
    setBanner(null);
    try {
      await rescheduleClassSession(rescheduleTargetId, {
        newDate: rescheduleDate,
        newStartTime: rescheduleStart,
        newEndTime: rescheduleEnd,
      });
      setRescheduleTargetId(null);
      setBanner({ tone: 'present', text: 'Session rescheduled cleanly.' });
      await loadAll();
    } catch (err) {
      handleError(err, 'Could not reschedule session.');
    }
  };

  if (loading && !batch) {
    return (
      <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 text-sm text-[var(--tf-text-secondary)]">
        Loading batch workspace…
      </div>
    );
  }

  if (!batch) {
    return null;
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)]"
        >
          <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
          Back to Batches
        </button>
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

      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 flex flex-wrap items-start justify-between gap-4">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge tone={batch.status === 'ACTIVE' ? 'present' : 'neutral'}>{batch.status}</StatusBadge>
            <StatusBadge tone="leave">{batch.grade}</StatusBadge>
            {batch.code && <StatusBadge tone="finalized">{batch.code}</StatusBadge>}
          </div>
          <h1 className="mt-2 text-2xl font-bold text-[var(--tf-navy-900)]">{batch.name}</h1>
          <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
            Tutor: <strong className="text-[var(--tf-text-primary)]">{batch.assignedTutor?.fullName || 'Unassigned'}</strong> •
            Enrolled: <span className="font-mono font-semibold">{batch.activeEnrollmentCount}{batch.capacity ? ` / ${batch.capacity}` : ''}</span>
            {batch.defaultRoom && <> • Room: {batch.defaultRoom}</>}
          </p>
        </div>

        <button
          type="button"
          onClick={() => void handleToggleActive()}
          className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3.5 py-2 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
        >
          {batch.status === 'ACTIVE' ? 'Deactivate Batch' : 'Activate Batch'}
        </button>
      </section>

      <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white">
        <div role="tablist" aria-label="Batch sections" className="flex flex-wrap gap-1 border-b border-[var(--tf-border-subtle)] p-2">
          {(
            [
              { id: 'enrollments', label: `Students (${enrollments.length})`, icon: Users },
              { id: 'timetable', label: `Weekly Timetable (${schedules.length})`, icon: Clock },
              { id: 'sessions', label: `Class Sessions (${sessions.length})`, icon: CalendarDays },
            ] as const
          ).map((t) => {
            const Icon = t.icon;
            const active = activeTab === t.id;
            return (
              <button
                key={t.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setActiveTab(t.id)}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-2 text-xs font-semibold ${
                  active
                    ? 'bg-[var(--tf-blue-600)] text-white'
                    : 'text-[var(--tf-text-secondary)] hover:bg-[var(--tf-bg-subtle)]'
                }`}
              >
                <Icon className="h-3.5 w-3.5" aria-hidden="true" />
                {t.label}
              </button>
            );
          })}
        </div>

        <div className="p-6">
          {activeTab === 'enrollments' && (
            <div className="space-y-5">
              <form onSubmit={handleEnroll} className="grid gap-3 sm:grid-cols-4 items-end rounded-lg bg-[var(--tf-bg-canvas)] p-4 border border-[var(--tf-border-subtle)]">
                <div className="sm:col-span-2">
                  <label htmlFor="enroll-student" className="block text-xs font-semibold">Enroll Active Student</label>
                  <select
                    id="enroll-student"
                    value={selectedStudentId}
                    onChange={(e) => setSelectedStudentId(e.target.value)}
                    required
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                  >
                    <option value="">Select student…</option>
                    {activeStudents.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.fullName} (#{s.admissionNumber} • {s.grade})
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label htmlFor="enroll-date" className="block text-xs font-semibold">Effective From</label>
                  <input id="enroll-date" type="date" required value={enrolledFrom} onChange={(e) => setEnrolledFrom(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                </div>
                <button type="submit" className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-sm font-semibold text-white">
                  <Plus className="h-4 w-4" aria-hidden="true" />
                  Enroll
                </button>
              </form>

              {transferStudentId && (
                <form onSubmit={handleTransfer} className="rounded-lg border border-[var(--tf-blue-200)] bg-[var(--tf-blue-50)] p-4 grid gap-3 sm:grid-cols-4 items-end">
                  <div className="sm:col-span-2">
                    <label htmlFor="transfer-target" className="block text-xs font-semibold">Transfer To Batch</label>
                    <select id="transfer-target" value={targetBatchId} onChange={(e) => setTargetBatchId(e.target.value)} required className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                      <option value="">Choose target batch…</option>
                      {allBatches
                        .filter((b) => b.id !== batchId && b.status === 'ACTIVE')
                        .map((b) => (
                          <option key={b.id} value={b.id}>{b.name} ({b.grade})</option>
                        ))}
                    </select>
                  </div>
                  <div>
                    <label htmlFor="transfer-date" className="block text-xs font-semibold">Effective Date</label>
                    <input id="transfer-date" type="date" required value={transferDate} onChange={(e) => setTransferDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                  </div>
                  <div className="flex gap-2">
                    <button type="submit" className="flex-1 rounded-lg bg-[var(--tf-navy-900)] px-3 py-2 text-xs font-semibold text-white">Confirm</button>
                    <button type="button" onClick={() => setTransferStudentId(null)} className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold">Cancel</button>
                  </div>
                </form>
              )}

              <div className="space-y-2">
                {enrollments.map((enr) => (
                  <div key={enr.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
                    <div>
                      <span className="font-semibold text-[var(--tf-text-primary)]">{enr.studentName}</span>{' '}
                      <span className="font-mono text-xs text-[var(--tf-text-secondary)]">#{enr.admissionNumber}</span>
                      <div className="text-xs text-[var(--tf-text-secondary)]">
                        Effective: {enr.enrolledFrom}{enr.enrolledTo ? ` → ${enr.enrolledTo}` : ' → Present'}
                      </div>
                    </div>
                    <div className="flex items-center gap-2">
                      <StatusBadge tone={enr.status === 'ACTIVE' ? 'present' : enr.status === 'TRANSFERRED' ? 'late' : 'neutral'}>
                        {enr.status}
                      </StatusBadge>
                      {enr.status === 'ACTIVE' && (
                        <>
                          <button
                            type="button"
                            onClick={() => setTransferStudentId(enr.studentId)}
                            className="inline-flex items-center gap-1 rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold"
                          >
                            <ArrowRightLeft className="h-3 w-3" aria-hidden="true" />
                            Transfer
                          </button>
                          <button
                            type="button"
                            onClick={() => void handleWithdraw(enr.studentId)}
                            className="rounded-md border border-[#FCA5A5] bg-[#FEE2E2] px-2.5 py-1 text-xs font-semibold text-[#991B1B]"
                          >
                            Withdraw
                          </button>
                        </>
                      )}
                    </div>
                  </div>
                ))}
                {enrollments.length === 0 && (
                  <p className="text-sm text-[var(--tf-text-muted)]">This batch is currently empty.</p>
                )}
              </div>
            </div>
          )}

          {activeTab === 'timetable' && (
            <div className="space-y-5">
              <form onSubmit={handleAddSchedule} className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-canvas)] p-4 grid gap-3 sm:grid-cols-5 items-end">
                <div>
                  <label htmlFor="sched-day" className="block text-xs font-semibold">Day</label>
                  <select id="sched-day" value={dayOfWeek} onChange={(e) => setDayOfWeek(e.target.value as DayOfWeek)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm">
                    {DAYS_OF_WEEK.map((d) => <option key={d} value={d}>{d}</option>)}
                  </select>
                </div>
                <div>
                  <label htmlFor="sched-start" className="block text-xs font-semibold">Start</label>
                  <input id="sched-start" type="time" required value={startTime} onChange={(e) => setStartTime(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="sched-end" className="block text-xs font-semibold">End</label>
                  <input id="sched-end" type="time" required value={endTime} onChange={(e) => setEndTime(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="sched-room" className="block text-xs font-semibold">Room (optional)</label>
                  <input id="sched-room" type="text" value={scheduleRoom} onChange={(e) => setScheduleRoom(e.target.value)} placeholder="Room A" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div className="flex flex-col gap-1.5">
                  <label className="inline-flex items-center gap-1.5 text-[11px] font-medium">
                    <input type="checkbox" checked={spansNextDay} onChange={(e) => setSpansNextDay(e.target.checked)} />
                    Spans midnight
                  </label>
                  <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-3 py-2 text-xs font-semibold text-white">Add Slot</button>
                </div>
              </form>

              <div className="rounded-lg border border-[var(--tf-border-subtle)] p-4 flex flex-wrap items-end justify-between gap-3">
                <div className="flex flex-wrap gap-3 items-end">
                  <div>
                    <label htmlFor="gen-from" className="block text-xs font-semibold">Generate From</label>
                    <input id="gen-from" type="date" value={genFrom} onChange={(e) => setGenFrom(e.target.value)} className="mt-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-sm" />
                  </div>
                  <div>
                    <label htmlFor="gen-to" className="block text-xs font-semibold">Generate To</label>
                    <input id="gen-to" type="date" value={genTo} onChange={(e) => setGenTo(e.target.value)} className="mt-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-sm" />
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => void handleGenerateSessions()}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-navy-900)] px-4 py-2 text-xs font-semibold text-white"
                >
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                  Generate Class Sessions
                </button>
              </div>

              <div className="space-y-2">
                {schedules.map((s) => (
                  <div key={s.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
                    <div className="font-medium text-[var(--tf-text-primary)]">
                      {s.dayOfWeek} • <span className="font-mono">{s.startTime} – {s.endTime}</span>
                      {s.spansNextDay && ' (+1 day)'}
                      {s.room && <span className="text-xs text-[var(--tf-text-secondary)]"> • {s.room}</span>}
                    </div>
                    <span className="font-mono text-xs text-[var(--tf-text-secondary)]">From {s.effectiveFrom}</span>
                  </div>
                ))}
                {schedules.length === 0 && (
                  <p className="text-sm text-[var(--tf-text-muted)]">No recurring weekly slots defined yet.</p>
                )}
              </div>
            </div>
          )}

          {activeTab === 'sessions' && (
            <div className="space-y-5">
              <form onSubmit={handleCreateOneOff} className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-canvas)] p-4 grid gap-3 sm:grid-cols-5 items-end">
                <div>
                  <label htmlFor="oo-date" className="block text-xs font-semibold">One-Off Date</label>
                  <input id="oo-date" type="date" required value={oneOffDate} onChange={(e) => setOneOffDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="oo-start" className="block text-xs font-semibold">Start</label>
                  <input id="oo-start" type="time" required value={oneOffStart} onChange={(e) => setOneOffStart(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="oo-end" className="block text-xs font-semibold">End</label>
                  <input id="oo-end" type="time" required value={oneOffEnd} onChange={(e) => setOneOffEnd(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="oo-room" className="block text-xs font-semibold">Room</label>
                  <input id="oo-room" type="text" value={oneOffRoom} onChange={(e) => setOneOffRoom(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                </div>
                <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-3 py-2 text-xs font-semibold text-white">Add One-Off</button>
              </form>

              {rescheduleTargetId && (
                <form onSubmit={handleReschedule} className="rounded-lg border border-[var(--tf-blue-200)] bg-[var(--tf-blue-50)] p-4 grid gap-3 sm:grid-cols-4 items-end">
                  <div>
                    <label htmlFor="resched-date" className="block text-xs font-semibold">New Date</label>
                    <input id="resched-date" type="date" required value={rescheduleDate} onChange={(e) => setRescheduleDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                  </div>
                  <div>
                    <label htmlFor="resched-start" className="block text-xs font-semibold">New Start</label>
                    <input id="resched-start" type="time" required value={rescheduleStart} onChange={(e) => setRescheduleStart(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                  </div>
                  <div>
                    <label htmlFor="resched-end" className="block text-xs font-semibold">New End</label>
                    <input id="resched-end" type="time" required value={rescheduleEnd} onChange={(e) => setRescheduleEnd(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-2 text-sm" />
                  </div>
                  <div className="flex gap-2">
                    <button type="submit" className="flex-1 rounded-lg bg-[var(--tf-navy-900)] px-3 py-2 text-xs font-semibold text-white">Save</button>
                    <button type="button" onClick={() => setRescheduleTargetId(null)} className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold">Cancel</button>
                  </div>
                </form>
              )}

              <div className="space-y-2">
                {sessions.map((s) => (
                  <div key={s.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-mono font-semibold text-[var(--tf-text-primary)]">{s.sessionDate}</span>
                        <StatusBadge tone={sessionTone(s.status)}>{s.status}</StatusBadge>
                        <StatusBadge tone="leave">{s.sessionType}</StatusBadge>
                      </div>
                      <div className="mt-1 text-xs text-[var(--tf-text-secondary)] font-mono">
                        UTC: {s.startsAt} → {s.endsAt} {s.room ? `• ${s.room}` : ''}
                      </div>
                      {s.cancellationReason && (
                        <div className="mt-1 text-xs text-[#991B1B]">{s.cancellationReason}</div>
                      )}
                    </div>
                    {s.status === 'SCHEDULED' && (
                      <div className="flex gap-2">
                        <button
                          type="button"
                          onClick={() => setRescheduleTargetId(s.id)}
                          className="rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold"
                        >
                          Reschedule
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleCancelSession(s.id)}
                          className="inline-flex items-center gap-1 rounded-md border border-[#FCA5A5] bg-[#FEE2E2] px-2.5 py-1 text-xs font-semibold text-[#991B1B]"
                        >
                          <XCircle className="h-3.5 w-3.5" aria-hidden="true" />
                          Cancel
                        </button>
                      </div>
                    )}
                  </div>
                ))}
                {sessions.length === 0 && (
                  <p className="text-sm text-[var(--tf-text-muted)]">No sessions generated in this date range yet.</p>
                )}
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
