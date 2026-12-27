import React, { useCallback, useEffect, useState } from 'react';
import { BookMarked, CheckCircle2, Plus, RefreshCw } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { EmptyState } from '../../components/ui/EmptyState';
import { Modal } from '../../components/ui/Modal';
import { ApiError } from '../../shared/api/apiClient';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import {
  type EducationBoard,
  type SyllabusOverviewDto,
  type SyllabusStatus,
  createSyllabusChapter,
  fetchSyllabusOverview,
  updateSyllabusChapter,
} from './syllabusApi';

const BOARD_LABELS: Record<EducationBoard, string> = {
  STATE_BOARD: 'Tamil Nadu State Board',
  CBSE: 'CBSE',
  ICSE: 'ICSE',
  CUSTOM: 'Custom Syllabus',
};

export function SyllabusWorkspaceView() {
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [batchId, setBatchId] = useState('');
  const [boardFilter, setBoardFilter] = useState<EducationBoard | ''>('');
  const [overview, setOverview] = useState<SyllabusOverviewDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [working, setWorking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [modalOpen, setModalOpen] = useState(false);
  const [newBoard, setNewBoard] = useState<EducationBoard>('STATE_BOARD');
  const [newSubject, setNewSubject] = useState('');
  const [newChapter, setNewChapter] = useState('');
  const [newTopics, setNewTopics] = useState('');

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [batchPage, data] = await Promise.all([
        fetchBatches({ page: 0, size: 50 }),
        fetchSyllabusOverview({
          batchId: batchId || undefined,
          board: boardFilter || undefined,
        }),
      ]);
      setBatches(batchPage.items);
      setOverview(data);
      if (!batchId && batchPage.items.length > 0) setBatchId(batchPage.items[0].id);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load syllabus.');
    } finally {
      setLoading(false);
    }
  }, [batchId, boardFilter]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!batchId) return;
    setWorking(true);
    setError(null);
    try {
      await createSyllabusChapter({
        batchId,
        educationBoard: newBoard,
        subject: newSubject,
        chapterName: newChapter,
        topics: newTopics || undefined,
      });
      setModalOpen(false);
      setNewSubject('');
      setNewChapter('');
      setNewTopics('');
      await loadData();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to add chapter.');
    } finally {
      setWorking(false);
    }
  };

  const handleMarkStatus = async (entryId: string, status: SyllabusStatus, pct: number) => {
    setWorking(true);
    try {
      await updateSyllabusChapter(entryId, { status, completionPct: pct });
      await loadData();
    } finally {
      setWorking(false);
    }
  };

  const handleLogRevision = async (entryId: string) => {
    setWorking(true);
    try {
      await updateSyllabusChapter(entryId, { logRevision: true });
      await loadData();
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[#0F172A]">Syllabus &amp; Revision Tracker</h1>
          <p className="text-sm text-[#64748B]">
            Track State Board, CBSE, ICSE, or custom syllabus completion and revision sessions.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label="Filter syllabus by batch"
            value={batchId}
            onChange={(e) => setBatchId(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Batches</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name} ({b.grade})
              </option>
            ))}
          </select>
          <select
            aria-label="Filter syllabus by board"
            value={boardFilter}
            onChange={(e) => setBoardFilter(e.target.value as EducationBoard | '')}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Boards</option>
            <option value="STATE_BOARD">Tamil Nadu State Board</option>
            <option value="CBSE">CBSE</option>
            <option value="ICSE">ICSE</option>
            <option value="CUSTOM">Custom</option>
          </select>
          <Button
            variant="primary"
            size="sm"
            leftIcon={<Plus className="h-3.5 w-3.5" />}
            onClick={() => setModalOpen(true)}
          >
            Add Chapter
          </Button>
        </div>
      </div>

      {error && (
        <div role="alert" className="rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-800">
          {error}
        </div>
      )}

      {overview && (
        <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-3">
          <div className="flex items-center justify-between text-sm">
            <span className="font-semibold text-slate-800">Overall Syllabus Completion</span>
            <span className="font-mono font-bold text-indigo-600">
              {overview.overallCompletionPercentage}%
            </span>
          </div>
          <div className="h-2.5 w-full rounded-full bg-slate-100 overflow-hidden">
            <div
              className="h-full bg-indigo-600 rounded-full transition-all"
              style={{ width: `${Math.min(100, overview.overallCompletionPercentage)}%` }}
            />
          </div>

          {overview.subjectSummaries.length > 0 && (
            <div className="grid gap-3 pt-2 sm:grid-cols-3">
              {overview.subjectSummaries.map((s) => (
                <div key={s.subject} className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="flex items-center justify-between text-xs font-semibold text-slate-800">
                    <span>{s.subject}</span>
                    <span className="text-indigo-600">{s.completionPercentage}%</span>
                  </div>
                  <div className="mt-1 text-[11px] text-slate-500">
                    {s.completedChapters}/{s.totalChapters} chapters completed • {s.revisionChapters} revised
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {loading ? (
        <div className="rounded-xl border border-slate-200 bg-white p-6 text-sm text-slate-500">
          Loading syllabus…
        </div>
      ) : !overview || overview.entries.length === 0 ? (
        <EmptyState
          icon={<BookMarked className="h-6 w-6 text-slate-400" />}
          title="No syllabus chapters added yet"
          description="Add chapters and topics for State Board, CBSE, ICSE, or custom syllabus tracking."
          action={
            <Button variant="primary" size="sm" onClick={() => setModalOpen(true)}>
              Add Chapter
            </Button>
          }
        />
      ) : (
        <div className="space-y-2.5">
          {overview.entries.map((entry) => (
            <div
              key={entry.id}
              className="rounded-xl border border-slate-200 bg-white p-4 flex flex-wrap items-center justify-between gap-3"
            >
              <div className="space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <StatusBadge tone="finalized">{BOARD_LABELS[entry.educationBoard]}</StatusBadge>
                  <span className="text-xs font-semibold text-indigo-600">{entry.subject}</span>
                  <span className="text-xs text-slate-500">{entry.batchName}</span>
                </div>
                <div className="font-semibold text-sm text-slate-900">{entry.chapterName}</div>
                {entry.topics && <div className="text-xs text-slate-600">{entry.topics}</div>}
                <div className="text-[11px] text-slate-500">
                  Progress: <strong>{entry.completionPct}%</strong>
                  {entry.revisionCount > 0 && ` • Revised ${entry.revisionCount}x`}
                  {entry.completedDate && ` • Completed ${entry.completedDate}`}
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <StatusBadge
                  tone={
                    entry.status === 'COMPLETED' || entry.status === 'REVISION'
                      ? 'present'
                      : entry.status === 'IN_PROGRESS'
                        ? 'late'
                        : 'neutral'
                  }
                >
                  {entry.status.replace('_', ' ')}
                </StatusBadge>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={working}
                  onClick={() => void handleMarkStatus(entry.id, 'IN_PROGRESS', 50)}
                >
                  50%
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={working}
                  leftIcon={<CheckCircle2 className="h-3.5 w-3.5" />}
                  onClick={() => void handleMarkStatus(entry.id, 'COMPLETED', 100)}
                >
                  Complete
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={working}
                  leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                  onClick={() => void handleLogRevision(entry.id)}
                >
                  Revision +1
                </Button>
              </div>
            </div>
          ))}
        </div>
      )}

      <Modal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title="Add Syllabus Chapter"
      >
        <form onSubmit={handleCreate} className="space-y-3 text-sm">
          <div>
            <label className="block text-xs font-semibold mb-1">Education Board *</label>
            <select
              value={newBoard}
              onChange={(e) => setNewBoard(e.target.value as EducationBoard)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            >
              <option value="STATE_BOARD">Tamil Nadu State Board</option>
              <option value="CBSE">CBSE</option>
              <option value="ICSE">ICSE</option>
              <option value="CUSTOM">Custom Syllabus</option>
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Subject *</label>
            <input
              type="text"
              required
              value={newSubject}
              onChange={(e) => setNewSubject(e.target.value)}
              placeholder="e.g., Mathematics"
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Chapter Name *</label>
            <input
              type="text"
              required
              value={newChapter}
              onChange={(e) => setNewChapter(e.target.value)}
              placeholder="e.g., Chapter 3 — Algebra"
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Key Topics</label>
            <textarea
              rows={2}
              value={newTopics}
              onChange={(e) => setNewTopics(e.target.value)}
              placeholder="Linear equations, Quadratics, Matrices..."
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" size="sm" onClick={() => setModalOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" loading={working}>
              Add Chapter
            </Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
