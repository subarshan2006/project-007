import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CalendarOff,
  CheckCircle2,
  Eye,
  GraduationCap,
  Plus,
  Trash2,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { BatchDetailPanel } from './BatchDetailPanel';
import {
  type BatchDto,
  type BatchStatus,
  type ClassSessionDto,
  type HolidayDto,
  type TutorDto,
  createBatch,
  createHoliday,
  createTutor,
  deleteHoliday,
  fetchBatches,
  fetchClassSessions,
  fetchHolidays,
  fetchTutors,
} from './batchesApi';

type SubView = 'batches' | 'sessions' | 'tutors' | 'holidays';

export function BatchesWorkspaceView() {
  const { hasPermission } = useAuth();
  const { mode } = useWorkspaceMode();
  const canManageBatches = hasPermission('BATCH_MANAGE');
  const assignedScope = mode === 'tutor' || !hasPermission('BATCH_VIEW_ALL') ? 'ASSIGNED' : 'ALL';

  const [subView, setSubView] = useState<SubView>('batches');
  const [selectedBatchId, setSelectedBatchId] = useState<string | null>(null);

  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [tutors, setTutors] = useState<TutorDto[]>([]);
  const [holidays, setHolidays] = useState<HolidayDto[]>([]);
  const [sessions, setSessions] = useState<ClassSessionDto[]>([]);

  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<BatchStatus | ''>('');
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Create Batch
  const [showCreateBatch, setShowCreateBatch] = useState(false);
  const [bName, setBName] = useState('');
  const [bCode, setBCode] = useState('');
  const [bGrade, setBGrade] = useState('');
  const [bSubjects, setBSubjects] = useState('');
  const [bCapacity, setBCapacity] = useState('');
  const [bTutorId, setBTutorId] = useState('');
  const [bRoom, setBRoom] = useState('');

  // Create Tutor
  const [tName, setTName] = useState('');
  const [tEmail, setTEmail] = useState('');
  const [tPhone, setTPhone] = useState('');
  const [tSubjects, setTSubjects] = useState('');

  // Create Holiday
  const [hDate, setHDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [hName, setHName] = useState('');
  const [hBatchId, setHBatchId] = useState('');

  const loadAll = useCallback(async () => {
    try {
      const from = new Date();
      from.setDate(from.getDate() - 7);
      const to = new Date();
      to.setDate(to.getDate() + 30);

      const [batchPage, tutorList, holidayList, sessionList] = await Promise.all([
        fetchBatches({ query, status: statusFilter, scope: assignedScope, page: 0, size: 50 }),
        canManageBatches ? fetchTutors() : Promise.resolve([]),
        canManageBatches ? fetchHolidays() : Promise.resolve([]),
        fetchClassSessions({
          fromDate: from.toISOString().slice(0, 10),
          toDate: to.toISOString().slice(0, 10),
          scope: assignedScope,
        }),
      ]);
      setBatches(batchPage.items);
      setTutors(tutorList);
      setHolidays(holidayList);
      setSessions(sessionList);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load batches and timetable.',
      });
    }
  }, [query, statusFilter, assignedScope, canManageBatches]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleCreateBatch = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createBatch({
        name: bName,
        code: bCode || undefined,
        grade: bGrade,
        subjects: bSubjects.split(',').map((s) => s.trim()).filter(Boolean),
        capacity: bCapacity ? Number(bCapacity) : undefined,
        assignedTutorId: bTutorId || undefined,
        defaultRoom: bRoom || undefined,
      });
      setShowCreateBatch(false);
      setBName('');
      setBCode('');
      setBGrade('');
      setBSubjects('');
      setBCapacity('');
      setBTutorId('');
      setBRoom('');
      setBanner({ tone: 'present', text: `Batch "${created.name}" created.` });
      await loadAll();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof ApiError ? err.message : 'Failed to create batch.' });
    }
  };

  const handleCreateTutor = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createTutor({
        fullName: tName,
        email: tEmail || undefined,
        phone: tPhone || undefined,
        subjects: tSubjects.split(',').map((s) => s.trim()).filter(Boolean),
      });
      setTName('');
      setTEmail('');
      setTPhone('');
      setTSubjects('');
      setBanner({ tone: 'present', text: `Tutor "${created.fullName}" added.` });
      await loadAll();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof ApiError ? err.message : 'Failed to add tutor.' });
    }
  };

  const handleCreateHoliday = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createHoliday({
        holidayDate: hDate,
        name: hName,
        batchId: hBatchId || undefined,
      });
      setHName('');
      setHBatchId('');
      setBanner({
        tone: 'present',
        text: `Holiday "${created.name}" added (${created.cancelledSessionsCount} scheduled sessions cancelled).`,
      });
      await loadAll();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof ApiError ? err.message : 'Failed to add holiday.' });
    }
  };

  const handleDeleteHoliday = async (id: string) => {
    setBanner(null);
    try {
      await deleteHoliday(id);
      await loadAll();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'Unable to delete holiday.' });
    }
  };

  if (selectedBatchId) {
    return (
      <BatchDetailPanel
        batchId={selectedBatchId}
        allBatches={batches}
        onBack={() => setSelectedBatchId(null)}
        onChanged={() => void loadAll()}
      />
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">Batches & Timetable</h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Class groups, tutor assignments, student transfers, weekly recurring timetables, and session generation.
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          {(
            [
              { id: 'batches', label: `Batches (${batches.length})` },
              { id: 'sessions', label: `Sessions (${sessions.length})` },
              ...(canManageBatches
                ? [
                    { id: 'tutors' as const, label: `Tutors (${tutors.length})` },
                    { id: 'holidays' as const, label: `Holidays (${holidays.length})` },
                  ]
                : []),
            ] as const
          ).map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setSubView(item.id)}
              className={`rounded-lg px-3 py-2 text-xs font-semibold ${
                subView === item.id
                  ? 'bg-[var(--tf-navy-900)] text-white'
                  : 'border border-[var(--tf-border-input)] bg-white text-[var(--tf-text-primary)]'
              }`}
            >
              {item.label}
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

      {subView === 'batches' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2 flex-1">
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search batch name, code, or grade…"
                aria-label="Search batches"
                className="flex-1 min-w-[200px] rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
              <select
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as BatchStatus | '')}
                aria-label="Filter batches by status"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="">All Statuses</option>
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
              </select>
            </div>
            {canManageBatches && (
              <button
                type="button"
                onClick={() => setShowCreateBatch((v) => !v)}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white"
              >
                <Plus className="h-4 w-4" aria-hidden="true" />
                Create Batch
              </button>
            )}
          </div>

          {showCreateBatch && (
            <form onSubmit={handleCreateBatch} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 grid gap-4 sm:grid-cols-3">
              <div>
                <label htmlFor="b-name" className="block text-xs font-semibold">Batch Name *</label>
                <input id="b-name" type="text" required value={bName} onChange={(e) => setBName(e.target.value)} placeholder="Grade 10 Evening Maths" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="b-code" className="block text-xs font-semibold">Batch Code</label>
                <input id="b-code" type="text" value={bCode} onChange={(e) => setBCode(e.target.value)} placeholder="G10-MTH-EVE" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="b-grade" className="block text-xs font-semibold">Grade *</label>
                <input id="b-grade" type="text" required value={bGrade} onChange={(e) => setBGrade(e.target.value)} placeholder="Grade 10" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="b-subjects" className="block text-xs font-semibold">Subjects (comma-separated)</label>
                <input id="b-subjects" type="text" value={bSubjects} onChange={(e) => setBSubjects(e.target.value)} placeholder="Mathematics" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="b-capacity" className="block text-xs font-semibold">Capacity (optional)</label>
                <input id="b-capacity" type="number" min={1} value={bCapacity} onChange={(e) => setBCapacity(e.target.value)} placeholder="25" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="b-tutor" className="block text-xs font-semibold">Assigned Tutor</label>
                <select id="b-tutor" value={bTutorId} onChange={(e) => setBTutorId(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                  <option value="">Unassigned</option>
                  {tutors.map((t) => <option key={t.id} value={t.id}>{t.fullName}</option>)}
                </select>
              </div>
              <div className="sm:col-span-2">
                <label htmlFor="b-room" className="block text-xs font-semibold">Default Room</label>
                <input id="b-room" type="text" value={bRoom} onChange={(e) => setBRoom(e.target.value)} placeholder="Room 201" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div className="flex items-end justify-end gap-2">
                <button type="button" onClick={() => setShowCreateBatch(false)} className="rounded-lg border border-[var(--tf-border-input)] px-4 py-2 text-xs font-semibold">Cancel</button>
                <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white">Save Batch</button>
              </div>
            </form>
          )}

          <div className="grid gap-4 md:grid-cols-2">
            {batches.map((b) => (
              <div key={b.id} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 flex flex-col justify-between gap-4">
                <div>
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <StatusBadge tone={b.status === 'ACTIVE' ? 'present' : 'neutral'}>{b.status}</StatusBadge>
                      <StatusBadge tone="leave">{b.grade}</StatusBadge>
                    </div>
                    <span className="font-mono text-xs text-[var(--tf-text-secondary)]">
                      {b.activeEnrollmentCount}{b.capacity ? `/${b.capacity}` : ''} students
                    </span>
                  </div>
                  <h2 className="mt-2 text-lg font-bold text-[var(--tf-navy-900)]">{b.name}</h2>
                  <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                    Tutor: {b.assignedTutor?.fullName || 'Unassigned'} • Subjects: {b.subjects.join(', ') || '—'}
                  </p>
                </div>
                <div className="flex justify-end">
                  <button
                    type="button"
                    onClick={() => setSelectedBatchId(b.id)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                  >
                    <Eye className="h-3.5 w-3.5" aria-hidden="true" />
                    Manage Batch & Timetable
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {subView === 'sessions' && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Upcoming & Recent Class Sessions</h2>
          {sessions.map((s) => (
            <div key={s.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
              <div>
                <span className="font-semibold text-[var(--tf-text-primary)]">{s.batchName}</span>{' '}
                <span className="font-mono text-xs text-[var(--tf-text-secondary)]">• {s.sessionDate}</span>
                <div className="font-mono text-xs text-[var(--tf-text-secondary)]">{s.startsAt} → {s.endsAt}</div>
              </div>
              <div className="flex items-center gap-2">
                <StatusBadge tone={s.status === 'SCHEDULED' ? 'present' : s.status === 'RESCHEDULED' ? 'late' : 'absent'}>
                  {s.status}
                </StatusBadge>
                <StatusBadge tone="leave">{s.sessionType}</StatusBadge>
              </div>
            </div>
          ))}
          {sessions.length === 0 && (
            <p className="text-sm text-[var(--tf-text-muted)]">No class sessions generated yet. Open a batch to generate sessions.</p>
          )}
        </div>
      )}

      {subView === 'tutors' && (
        <div className="space-y-4">
          <form onSubmit={handleCreateTutor} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 grid gap-3 sm:grid-cols-5 items-end">
            <div>
              <label htmlFor="t-name" className="block text-xs font-semibold">Tutor Name *</label>
              <input id="t-name" type="text" required value={tName} onChange={(e) => setTName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="t-email" className="block text-xs font-semibold">Email</label>
              <input id="t-email" type="email" value={tEmail} onChange={(e) => setTEmail(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="t-phone" className="block text-xs font-semibold">Phone</label>
              <input id="t-phone" type="tel" value={tPhone} onChange={(e) => setTPhone(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="t-subj" className="block text-xs font-semibold">Subjects</label>
              <input id="t-subj" type="text" value={tSubjects} onChange={(e) => setTSubjects(e.target.value)} placeholder="Mathematics, Physics" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <button type="submit" className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-3 py-2 text-xs font-semibold text-white">
              <GraduationCap className="h-4 w-4" aria-hidden="true" />
              Add Tutor
            </button>
          </form>

          <div className="grid gap-3 md:grid-cols-2">
            {tutors.map((t) => (
              <div key={t.id} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
                <div className="flex items-center justify-between">
                  <span className="font-semibold text-[var(--tf-text-primary)]">{t.fullName}</span>
                  <StatusBadge tone="present">{t.status}</StatusBadge>
                </div>
                <div className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                  {t.subjects.join(', ') || 'General'} {t.email ? `• ${t.email}` : ''}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {subView === 'holidays' && (
        <div className="space-y-4">
          <form onSubmit={handleCreateHoliday} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 grid gap-3 sm:grid-cols-4 items-end">
            <div>
              <label htmlFor="h-date" className="block text-xs font-semibold">Holiday Date *</label>
              <input id="h-date" type="date" required value={hDate} onChange={(e) => setHDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="h-name" className="block text-xs font-semibold">Holiday Name *</label>
              <input id="h-name" type="text" required value={hName} onChange={(e) => setHName(e.target.value)} placeholder="Republic Day" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="h-batch" className="block text-xs font-semibold">Scope</label>
              <select id="h-batch" value={hBatchId} onChange={(e) => setHBatchId(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                <option value="">Centre-Wide</option>
                {batches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </select>
            </div>
            <button type="submit" className="inline-flex items-center justify-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-3 py-2 text-xs font-semibold text-white">
              <CalendarOff className="h-4 w-4" aria-hidden="true" />
              Add Holiday
            </button>
          </form>

          <div className="space-y-2">
            {holidays.map((h) => (
              <div key={h.id} className="flex items-center justify-between rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 text-sm">
                <div>
                  <span className="font-mono font-semibold text-[var(--tf-navy-900)]">{h.holidayDate}</span>{' '}
                  <span className="font-semibold text-[var(--tf-text-primary)]">• {h.name}</span>
                </div>
                <button
                  type="button"
                  onClick={() => void handleDeleteHoliday(h.id)}
                  className="inline-flex items-center gap-1 rounded-md border border-[#FCA5A5] bg-[#FEE2E2] px-2.5 py-1 text-xs font-semibold text-[#991B1B]"
                >
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                  Delete
                </button>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
