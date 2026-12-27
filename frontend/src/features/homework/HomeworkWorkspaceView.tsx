import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  BookOpenCheck,
  CheckCircle2,
  Plus,
  Send,
} from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { EmptyState } from '../../components/ui/EmptyState';
import { Modal } from '../../components/ui/Modal';
import { ApiError } from '../../shared/api/apiClient';
import { enqueueOfflineOperation, isOfflineNetworkError } from '../../shared/offline/offlineQueue';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type HomeworkAssignmentDto,
  type HomeworkStatus,
  type HomeworkSubmissionDto,
  createHomework,
  fetchHomework,
  updateHomeworkSubmission,
} from './homeworkApi';

const STATUS_TONE: Record<HomeworkStatus, 'present' | 'absent' | 'late' | 'neutral'> = {
  COMPLETED: 'present',
  PARTIALLY_COMPLETED: 'late',
  ASSIGNED: 'neutral',
  PENDING: 'late',
  OVERDUE: 'absent',
};

export function HomeworkWorkspaceView() {
  const [assignments, setAssignments] = useState<HomeworkAssignmentDto[]>([]);
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [students, setStudents] = useState<StudentDto[]>([]);
  const [filterBatchId, setFilterBatchId] = useState('');
  const [filterStatus, setFilterStatus] = useState<HomeworkStatus | ''>('');
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [working, setWorking] = useState(false);
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Assign Homework modal
  const [modalOpen, setModalOpen] = useState(false);
  const [targetType, setTargetType] = useState<'batch' | 'student'>('batch');
  const [batchId, setBatchId] = useState('');
  const [studentId, setStudentId] = useState('');
  const [subject, setSubject] = useState('');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [dueDate, setDueDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [notifyParents, setNotifyParents] = useState(true);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [hwList, batchPage, stuPage] = await Promise.all([
        fetchHomework({
          batchId: filterBatchId || undefined,
          status: filterStatus || undefined,
        }),
        fetchBatches({ page: 0, size: 50 }),
        fetchStudents({ status: 'ACTIVE', page: 0, size: 100 }),
      ]);
      setAssignments(hwList);
      setBatches(batchPage.items);
      setStudents(stuPage.items);
      if (!selectedId && hwList.length > 0) setSelectedId(hwList[0].id);
      if (!batchId && batchPage.items.length > 0) setBatchId(batchPage.items[0].id);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Failed to load homework.',
      });
    } finally {
      setLoading(false);
    }
  }, [filterBatchId, filterStatus, selectedId, batchId]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const selected = assignments.find((a) => a.id === selectedId) ?? assignments[0] ?? null;

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setWorking(true);
    setBanner(null);
    try {
      const created = await createHomework({
        batchId: targetType === 'batch' ? batchId : undefined,
        studentId: targetType === 'student' ? studentId : undefined,
        subject,
        title,
        description: description || undefined,
        dueDate,
        notifyParents,
      });
      setModalOpen(false);
      setSubject('');
      setTitle('');
      setDescription('');
      setSelectedId(created.id);
      setBanner({
        tone: 'present',
        text: `Assigned "${created.title}" to ${created.totalStudents} student(s).`,
      });
      await loadData();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to assign homework.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleSubmissionChange = async (
    sub: HomeworkSubmissionDto,
    nextStatus: HomeworkStatus,
    remarks: string,
    notifyParent: boolean
  ) => {
    setWorking(true);
    setBanner(null);
    try {
      await updateHomeworkSubmission(sub.id, {
        status: nextStatus,
        tutorRemarks: remarks || undefined,
        notifyParent,
      });
      await loadData();
      if (notifyParent) {
        setBanner({ tone: 'present', text: `Updated ${sub.studentName} and notified parent.` });
      }
    } catch (err) {
      if (isOfflineNetworkError(err)) {
        await enqueueOfflineOperation({
          dedupKey: `homework:${sub.id}`,
          operationType: 'HOMEWORK_UPDATE',
          label: `Homework ${sub.studentName}: ${nextStatus}`,
          endpoint: `/api/v1/homework/submissions/${encodeURIComponent(sub.id)}`,
          method: 'PATCH',
          payload: {
            status: nextStatus,
            tutorRemarks: remarks || undefined,
            notifyParent: false,
          },
        });
        setBanner({
          tone: 'present',
          text: `Offline mode: saved ${sub.studentName}'s homework status (${nextStatus}) locally for sync.`,
        });
      } else {
        setBanner({
          tone: 'absent',
          text: err instanceof ApiError ? err.message : 'Failed to update submission.',
        });
      }
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[#0F172A]">Homework Management</h1>
          <p className="text-sm text-[#64748B]">
            Assign batch or individual homework, track completion, and notify parents.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label="Filter homework by batch"
            value={filterBatchId}
            onChange={(e) => setFilterBatchId(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Batches</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name}
              </option>
            ))}
          </select>
          <select
            aria-label="Filter homework by status"
            value={filterStatus}
            onChange={(e) => setFilterStatus(e.target.value as HomeworkStatus | '')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Statuses</option>
            <option value="ASSIGNED">Assigned</option>
            <option value="PENDING">Pending</option>
            <option value="OVERDUE">Overdue</option>
            <option value="PARTIALLY_COMPLETED">Partially Completed</option>
            <option value="COMPLETED">Completed</option>
          </select>
          <Button
            variant="primary"
            size="sm"
            leftIcon={<Plus className="h-3.5 w-3.5" />}
            onClick={() => setModalOpen(true)}
          >
            Assign Homework
          </Button>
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
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" />
          ) : (
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" />
          )}
          <span>{banner.text}</span>
        </div>
      )}

      {loading ? (
        <div className="rounded-xl border border-slate-200 bg-white p-6 text-sm text-slate-500">
          Loading homework assignments…
        </div>
      ) : assignments.length === 0 ? (
        <EmptyState
          icon={<BookOpenCheck className="h-6 w-6 text-slate-400" />}
          title="No homework assignments"
          description="Create a batch or individual homework task to track completion and notify parents."
          action={
            <Button variant="primary" size="sm" onClick={() => setModalOpen(true)}>
              Assign Homework
            </Button>
          }
        />
      ) : (
        <div className="grid gap-5 lg:grid-cols-12">
          {/* Assignment List */}
          <div className="lg:col-span-5 space-y-2.5">
            {assignments.map((hw) => {
              const active = selected?.id === hw.id;
              return (
                <button
                  key={hw.id}
                  type="button"
                  onClick={() => setSelectedId(hw.id)}
                  className={`w-full text-left rounded-xl border p-4 transition ${
                    active
                      ? 'border-indigo-500 bg-indigo-50/40 ring-1 ring-indigo-500'
                      : 'border-slate-200 bg-white hover:bg-slate-50'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <span className="text-[11px] font-semibold uppercase tracking-wide text-indigo-600">
                        {hw.subject} • {hw.batchName || hw.studentName}
                      </span>
                      <div className="font-semibold text-sm text-slate-900 mt-0.5">{hw.title}</div>
                    </div>
                    {hw.overdue ? (
                      <StatusBadge tone="absent">Overdue</StatusBadge>
                    ) : (
                      <StatusBadge tone="present">
                        {hw.completedCount}/{hw.totalStudents} Done
                      </StatusBadge>
                    )}
                  </div>
                  <div className="mt-2 flex items-center justify-between text-xs text-slate-500">
                    <span>Due: {hw.dueDate}</span>
                    <span>{hw.pendingCount} pending</span>
                  </div>
                </button>
              );
            })}
          </div>

          {/* Submission Review Table */}
          {selected && (
            <div className="lg:col-span-7 rounded-xl border border-slate-200 bg-white p-5 space-y-4">
              <div className="border-b border-slate-200 pb-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <span className="text-xs font-semibold text-indigo-600">{selected.subject}</span>
                    <h2 className="text-lg font-bold text-slate-900">{selected.title}</h2>
                  </div>
                  <span className="font-mono text-xs text-slate-500">Due {selected.dueDate}</span>
                </div>
                {selected.description && (
                  <p className="mt-1.5 text-xs text-slate-600">{selected.description}</p>
                )}
              </div>

              <div className="space-y-2.5">
                {selected.submissions.map((sub) => (
                  <SubmissionRow
                    key={sub.id}
                    sub={sub}
                    working={working}
                    onUpdate={handleSubmissionChange}
                  />
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      <Modal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title="Assign Homework"
        description="Assign homework to a whole batch or an individual student."
      >
        <form onSubmit={handleCreate} className="space-y-3.5 text-sm">
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => setTargetType('batch')}
              className={`flex-1 rounded-lg border py-2 text-xs font-semibold ${
                targetType === 'batch'
                  ? 'border-indigo-600 bg-indigo-50 text-indigo-700'
                  : 'border-slate-200 text-slate-600'
              }`}
            >
              Complete Batch
            </button>
            <button
              type="button"
              onClick={() => setTargetType('student')}
              className={`flex-1 rounded-lg border py-2 text-xs font-semibold ${
                targetType === 'student'
                  ? 'border-indigo-600 bg-indigo-50 text-indigo-700'
                  : 'border-slate-200 text-slate-600'
              }`}
            >
              Individual Student
            </button>
          </div>

          {targetType === 'batch' ? (
            <div>
              <label className="block text-xs font-semibold mb-1">Batch *</label>
              <select
                required
                value={batchId}
                onChange={(e) => setBatchId(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
              >
                <option value="">Select Batch…</option>
                {batches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name} ({b.grade})
                  </option>
                ))}
              </select>
            </div>
          ) : (
            <div>
              <label className="block text-xs font-semibold mb-1">Student *</label>
              <select
                required
                value={studentId}
                onChange={(e) => setStudentId(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
              >
                <option value="">Select Student…</option>
                {students.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.fullName} (#{s.admissionNumber})
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="grid gap-3 sm:grid-cols-2">
            <div>
              <label className="block text-xs font-semibold mb-1">Subject *</label>
              <input
                type="text"
                required
                value={subject}
                onChange={(e) => setSubject(e.target.value)}
                placeholder="e.g., Mathematics"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Due Date *</label>
              <input
                type="date"
                required
                value={dueDate}
                onChange={(e) => setDueDate(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs font-mono"
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-semibold mb-1">Homework Title *</label>
            <input
              type="text"
              required
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g., Complete Ex 3.4 problems 1 to 15"
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            />
          </div>

          <div>
            <label className="block text-xs font-semibold mb-1">Instructions / Notes</label>
            <textarea
              rows={2}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Optional guidance or page numbers..."
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            />
          </div>

          <label className="inline-flex items-center gap-2 text-xs text-slate-700">
            <input
              type="checkbox"
              checked={notifyParents}
              onChange={(e) => setNotifyParents(e.target.checked)}
            />
            Send WhatsApp notification to parents upon assignment
          </label>

          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" size="sm" onClick={() => setModalOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" loading={working}>
              Save &amp; Assign
            </Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}

function SubmissionRow({
  sub,
  working,
  onUpdate,
}: {
  sub: HomeworkSubmissionDto;
  working: boolean;
  onUpdate: (
    sub: HomeworkSubmissionDto,
    status: HomeworkStatus,
    remarks: string,
    notifyParent: boolean
  ) => void;
}) {
  const [status, setStatus] = useState<HomeworkStatus>(sub.status);
  const [remarks, setRemarks] = useState(sub.tutorRemarks ?? '');

  useEffect(() => {
    setStatus(sub.status);
    setRemarks(sub.tutorRemarks ?? '');
  }, [sub.status, sub.tutorRemarks]);

  return (
    <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3 space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="text-xs">
          <strong className="text-slate-900">{sub.studentName}</strong>{' '}
          <span className="font-mono text-slate-500">#{sub.admissionNumber}</span>
        </div>
        <StatusBadge tone={STATUS_TONE[sub.status]}>{sub.status.replace('_', ' ')}</StatusBadge>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <select
          aria-label={`Status for ${sub.studentName}`}
          value={status}
          onChange={(e) => setStatus(e.target.value as HomeworkStatus)}
          className="rounded border border-slate-300 bg-white px-2 py-1 text-xs"
        >
          <option value="ASSIGNED">Assigned</option>
          <option value="COMPLETED">Completed</option>
          <option value="PARTIALLY_COMPLETED">Partially Completed</option>
          <option value="PENDING">Pending</option>
          <option value="OVERDUE">Overdue</option>
        </select>

        <input
          type="text"
          value={remarks}
          onChange={(e) => setRemarks(e.target.value)}
          placeholder="Tutor remarks…"
          className="flex-1 min-w-[140px] rounded border border-slate-300 bg-white px-2.5 py-1 text-xs"
        />

        <Button
          variant="secondary"
          size="sm"
          disabled={working}
          onClick={() => onUpdate(sub, status, remarks, false)}
        >
          Save
        </Button>
        <Button
          variant="primary"
          size="sm"
          disabled={working}
          leftIcon={<Send className="h-3 w-3" />}
          onClick={() => onUpdate(sub, status, remarks, true)}
        >
          Notify Parent
        </Button>
      </div>
    </div>
  );
}
