import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  ClipboardList,
  Plus,
  Send,
  Trash2,
  Users,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type SessionStudentRosterItem,
  type SessionUpdateDto,
  type TamilPreviewDto,
  type TodaySessionSummary,
  extractSessionSheetImage,
  fetchRecentSessionUpdates,
  fetchSessionUpdateContext,
  previewSessionUpdateTamil,
  sendBatchSessionUpdate,
  sendStudentSessionUpdates,
} from './sessionUpdatesApi';

const TOPIC_CHIPS = [
  'Quadratic Equations',
  'Trigonometry',
  'Algebra',
  'Mensuration',
  "Newton's Laws",
  'Organic Chemistry',
  'Grammar',
];

const ACTION_CHIPS = [
  'Explained',
  'Practiced sums',
  'Completed exercise',
  'Revised chapter',
  'Test conducted',
];

type WorkspaceTab = 'batch' | 'student' | 'image' | 'history';

interface EditableRow {
  rowKey: string;
  studentId: string;
  extractedStudentName?: string;
  topics: string;
  sessionCovered: string;
  homework: string;
  tamilTopics: string;
  tamilSessionCovered: string;
  confidenceScore?: number | null;
}

function makeRowKey() {
  return `${Date.now()}-${Math.random().toString(16).slice(2, 8)}`;
}

export function SessionUpdatesWorkspaceView() {
  const [tab, setTab] = useState<WorkspaceTab>('batch');
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [allStudents, setAllStudents] = useState<StudentDto[]>([]);
  const [todaySessions, setTodaySessions] = useState<TodaySessionSummary[]>([]);
  const [roster, setRoster] = useState<SessionStudentRosterItem[]>([]);
  const [recentUpdates, setRecentUpdates] = useState<SessionUpdateDto[]>([]);

  const [selectedDate, setSelectedDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [selectedBatchId, setSelectedBatchId] = useState('');
  const [selectedSessionId, setSelectedSessionId] = useState('');

  // Batch-wise form
  const [batchTopics, setBatchTopics] = useState('');
  const [batchCovered, setBatchCovered] = useState('');
  const [batchHomework, setBatchHomework] = useState('');
  const [batchTamilPreview, setBatchTamilPreview] = useState<TamilPreviewDto | null>(null);
  const [selectedBatchStudentIds, setSelectedBatchStudentIds] = useState<string[]>([]);
  const [onlyPresentStudents, setOnlyPresentStudents] = useState(true);

  // Per-student rows
  const [studentRows, setStudentRows] = useState<EditableRow[]>([
    {
      rowKey: makeRowKey(),
      studentId: '',
      topics: '',
      sessionCovered: '',
      homework: '',
      tamilTopics: '',
      tamilSessionCovered: '',
    },
  ]);

  // Image upload & OCR review
  const [imageFile, setImageFile] = useState<File | null>(null);
  const [imagePreviewUrl, setImagePreviewUrl] = useState<string | null>(null);
  const [extractionNote, setExtractionNote] = useState<string | null>(null);
  const [extractedRows, setExtractedRows] = useState<EditableRow[]>([]);

  const [loading, setLoading] = useState(true);
  const [working, setWorking] = useState(false);
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  const loadBaseData = useCallback(async () => {
    setLoading(true);
    try {
      const [batchPage, studentPage, history] = await Promise.all([
        fetchBatches({ page: 0, size: 50 }),
        fetchStudents({ status: 'ACTIVE', page: 0, size: 100 }),
        fetchRecentSessionUpdates(),
      ]);
      setBatches(batchPage.items);
      setAllStudents(studentPage.items);
      setRecentUpdates(history);
      if (!selectedBatchId && batchPage.items.length > 0) {
        setSelectedBatchId(batchPage.items[0].id);
      }
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Failed to load session update workspace.',
      });
    } finally {
      setLoading(false);
    }
  }, [selectedBatchId]);

  const loadContext = useCallback(async () => {
    try {
      const ctx = await fetchSessionUpdateContext({
        batchId: selectedBatchId || undefined,
        classSessionId: selectedSessionId || undefined,
        date: selectedDate,
      });
      setTodaySessions(ctx.todaySessions);
      setRoster(ctx.batchRoster);

      const defaultSelected = ctx.batchRoster
        .filter((s) => !onlyPresentStudents || s.attendanceStatus !== 'ABSENT')
        .map((s) => s.studentId);
      setSelectedBatchStudentIds(defaultSelected);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load batch session roster.',
      });
    }
  }, [selectedBatchId, selectedSessionId, selectedDate, onlyPresentStudents]);

  useEffect(() => {
    void loadBaseData();
  }, [loadBaseData]);

  useEffect(() => {
    void loadContext();
  }, [loadContext]);

  useEffect(() => {
    return () => {
      if (imagePreviewUrl) {
        URL.revokeObjectURL(imagePreviewUrl);
      }
    };
  }, [imagePreviewUrl]);

  const getStudentLanguage = (studentId: string): string => {
    const inRoster = roster.find((r) => r.studentId === studentId);
    if (inRoster) return inRoster.parentLanguage;
    const stu = allStudents.find((s) => s.id === studentId);
    const primary = stu?.guardians.find((g) => g.primaryContact) ?? stu?.guardians[0];
    return primary?.preferredLanguage ?? 'en';
  };

  const hasTamilInBatchSelection = selectedBatchStudentIds.some(
    (id) => getStudentLanguage(id) === 'ta'
  );

  useEffect(() => {
    if (!hasTamilInBatchSelection || (!batchTopics.trim() && !batchCovered.trim())) {
      setBatchTamilPreview(null);
      return;
    }
    const timer = window.setTimeout(() => {
      void previewSessionUpdateTamil({
        topics: batchTopics,
        sessionCovered: batchCovered,
        homework: batchHomework,
      })
        .then(setBatchTamilPreview)
        .catch(() => setBatchTamilPreview(null));
    }, 350);
    return () => window.clearTimeout(timer);
  }, [hasTamilInBatchSelection, batchTopics, batchCovered, batchHomework]);

  const handleBatchSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedBatchId) {
      setBanner({ tone: 'absent', text: 'Select a batch first.' });
      return;
    }
    setWorking(true);
    setBanner(null);
    try {
      const created = await sendBatchSessionUpdate({
        batchId: selectedBatchId,
        classSessionId: selectedSessionId || undefined,
        updateDate: selectedDate,
        topics: batchTopics,
        sessionCovered: batchCovered,
        homework: batchHomework || undefined,
        studentIds: selectedBatchStudentIds,
      });
      setBatchTopics('');
      setBatchCovered('');
      setBatchHomework('');
      setBatchTamilPreview(null);
      setBanner({
        tone: 'present',
        text: `Batch update dispatched: ${created.sentCount} sent, ${created.failedCount} failed (auto-delivered in each parent's preferred language).`,
      });
      setRecentUpdates(await fetchRecentSessionUpdates());
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to dispatch batch session update.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleStudentRowsSubmit = async (
    rowsToSend: EditableRow[],
    mode: 'STUDENT_WISE' | 'IMAGE_SHEET'
  ) => {
    const valid = rowsToSend.filter((r) => r.studentId && r.topics.trim() && r.sessionCovered.trim());
    if (valid.length === 0) {
      setBanner({
        tone: 'absent',
        text: 'Select a student and fill Topics and Session Covered for at least one row.',
      });
      return;
    }
    setWorking(true);
    setBanner(null);
    try {
      const created = await sendStudentSessionUpdates({
        batchId: selectedBatchId || undefined,
        classSessionId: selectedSessionId || undefined,
        updateDate: selectedDate,
        mode,
        entries: valid.map((r) => ({
          studentId: r.studentId,
          extractedStudentName: r.extractedStudentName,
          topics: r.topics,
          sessionCovered: r.sessionCovered,
          homework: r.homework || undefined,
          tamilTopics: r.tamilTopics || undefined,
          tamilSessionCovered: r.tamilSessionCovered || undefined,
          confidenceScore: r.confidenceScore ?? undefined,
        })),
      });
      setBanner({
        tone: 'present',
        text: `Sent ${created.sentCount} individual session update(s) (${created.failedCount} failed) in each parent's preferred language.`,
      });
      if (mode === 'IMAGE_SHEET') {
        setExtractedRows([]);
        setImageFile(null);
      } else {
        setStudentRows([
          {
            rowKey: makeRowKey(),
            studentId: '',
            topics: '',
            sessionCovered: '',
            homework: '',
            tamilTopics: '',
            tamilSessionCovered: '',
          },
        ]);
      }
      setRecentUpdates(await fetchRecentSessionUpdates());
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to send session updates.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleImagePick = (file: File | null) => {
    if (imagePreviewUrl) {
      URL.revokeObjectURL(imagePreviewUrl);
    }
    setImageFile(file);
    setImagePreviewUrl(file ? URL.createObjectURL(file) : null);
    setExtractedRows([]);
    setExtractionNote(null);
  };

  const handleExtractImage = async () => {
    if (!imageFile) {
      setBanner({ tone: 'absent', text: 'Choose a handwritten session sheet image first.' });
      return;
    }
    setWorking(true);
    setBanner(null);
    setExtractionNote(null);
    try {
      const res = await extractSessionSheetImage(imageFile, selectedBatchId || undefined);
      setExtractionNote(
        res.warning ||
          `Extracted ${res.rows.length} student row(s) via ${res.extractionMode}. Review matches and click Send.`
      );
      setExtractedRows(
        res.rows.map((r) => ({
          rowKey: makeRowKey(),
          studentId: r.matchedStudentId ?? '',
          extractedStudentName: r.extractedStudentName,
          topics: r.topics,
          sessionCovered: r.sessionCovered,
          homework: '',
          tamilTopics: r.tamilTopics ?? '',
          tamilSessionCovered: r.tamilSessionCovered ?? '',
          confidenceScore: r.ocrConfidence ?? null,
        }))
      );
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Image extraction failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">
            End-of-Session Parent Updates
          </h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Send batch-wise, student-wise, or handwritten image-sheet updates directly to parents in Tamil or English.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <input
            type="date"
            aria-label="Session update date"
            value={selectedDate}
            onChange={(e) => setSelectedDate(e.target.value)}
            className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 font-mono text-xs"
          />
          <select
            aria-label="Select batch"
            value={selectedBatchId}
            onChange={(e) => {
              setSelectedBatchId(e.target.value);
              setSelectedSessionId('');
            }}
            className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Batches / Individual</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name} ({b.grade})
              </option>
            ))}
          </select>
          {todaySessions.length > 0 && (
            <select
              aria-label="Pick today's scheduled session"
              value={selectedSessionId}
              onChange={(e) => {
                const sid = e.target.value;
                setSelectedSessionId(sid);
                const found = todaySessions.find((s) => s.id === sid);
                if (found) {
                  setSelectedBatchId(found.batchId);
                }
              }}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs"
            >
              <option value="">Optional: Today&apos;s Class Session…</option>
              {todaySessions.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.batchName} {s.subject ? `— ${s.subject}` : ''}
                </option>
              ))}
            </select>
          )}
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

      {/* Workspace Tabs */}
      <div className="flex flex-wrap gap-2 border-b border-[var(--tf-border-subtle)] pb-2">
        {(
          [
            { id: 'batch', label: 'Batch-Wise Update', icon: Users },
            { id: 'student', label: 'Per-Student Update', icon: ClipboardList },
            { id: 'image', label: 'Upload Sheet Image', icon: Camera },
            { id: 'history', label: `Sent Updates (${recentUpdates.length})`, icon: Send },
          ] as const
        ).map((item) => {
          const Icon = item.icon;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => setTab(item.id)}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition ${
                tab === item.id
                  ? 'bg-[var(--tf-navy-800)] text-white'
                  : 'bg-white text-[var(--tf-text-secondary)] border border-[var(--tf-border-input)] hover:bg-[var(--tf-bg-subtle)]'
              }`}
            >
              <Icon className="h-3.5 w-3.5" aria-hidden="true" />
              {item.label}
            </button>
          );
        })}
      </div>

      {/* TAB 1: Batch-Wise Update */}
      {tab === 'batch' && (
        <form
          onSubmit={handleBatchSubmit}
          className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4"
        >
          <div className="space-y-2">
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              <span className="font-semibold text-[var(--tf-text-secondary)]">Quick Topics:</span>
              {TOPIC_CHIPS.map((chip) => (
                <button
                  key={chip}
                  type="button"
                  onClick={() => setBatchTopics((prev) => (prev.trim() ? `${prev}, ${chip}` : chip))}
                  className="rounded-full border border-[var(--tf-border-input)] bg-[var(--tf-bg-subtle)] px-2.5 py-0.5 text-[11px] font-medium hover:bg-[var(--tf-blue-50)]"
                >
                  + {chip}
                </button>
              ))}
            </div>
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              <span className="font-semibold text-[var(--tf-text-secondary)]">Quick Actions:</span>
              {ACTION_CHIPS.map((chip) => (
                <button
                  key={chip}
                  type="button"
                  onClick={() => setBatchCovered((prev) => (prev.trim() ? `${prev}. ${chip}` : chip))}
                  className="rounded-full border border-[var(--tf-border-input)] bg-white px-2.5 py-0.5 text-[11px] font-medium hover:bg-[var(--tf-blue-50)]"
                >
                  + {chip}
                </button>
              ))}
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="su-b-topics" className="block text-xs font-semibold">
                Topics Covered *
              </label>
              <input
                id="su-b-topics"
                type="text"
                required
                value={batchTopics}
                onChange={(e) => setBatchTopics(e.target.value)}
                placeholder="e.g., Quadratic Equations, Ex 3.2"
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="su-b-hw" className="block text-xs font-semibold">
                Homework / Next Step (optional)
              </label>
              <input
                id="su-b-hw"
                type="text"
                value={batchHomework}
                onChange={(e) => setBatchHomework(e.target.value)}
                placeholder="e.g., Complete sums 1 to 10"
                className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
            </div>
          </div>

          <div>
            <label htmlFor="su-b-covered" className="block text-xs font-semibold">
              Session Covered Summary *
            </label>
            <textarea
              id="su-b-covered"
              rows={3}
              required
              value={batchCovered}
              onChange={(e) => setBatchCovered(e.target.value)}
              placeholder="What was explained, practiced, and completed in today's class..."
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>

          {hasTamilInBatchSelection && (
            <div className="rounded-lg border border-[var(--tf-blue-200)] bg-[var(--tf-blue-50)] p-3.5 space-y-1.5">
              <div className="flex items-center justify-between text-xs font-semibold text-[var(--tf-navy-900)]">
                <span>Automatic Tamil Translation Preview (no manual typing needed)</span>
                <StatusBadge tone="finalized">Auto Tamil</StatusBadge>
              </div>
              <p className="text-xs text-[var(--tf-text-primary)]">
                {batchTamilPreview?.sampleMessage ||
                  'Type English topics above — Tamil parents will automatically receive the translated Tamil message.'}
              </p>
            </div>
          )}

          {/* Student Target Checklist */}
          <div className="border-t border-[var(--tf-border-subtle)] pt-4 space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-[var(--tf-navy-800)]">
                Recipients ({selectedBatchStudentIds.length} of {roster.length} selected)
              </span>
              <label className="inline-flex items-center gap-1.5 text-xs">
                <input
                  type="checkbox"
                  checked={onlyPresentStudents}
                  onChange={(e) => setOnlyPresentStudents(e.target.checked)}
                />
                Exclude ABSENT students
              </label>
            </div>
            {roster.length === 0 ? (
              <p className="text-xs text-[var(--tf-text-muted)]">
                {loading ? 'Loading batch students…' : 'Select a batch with enrolled students above.'}
              </p>
            ) : (
              <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
                {roster.map((stu) => {
                  const checked = selectedBatchStudentIds.includes(stu.studentId);
                  return (
                    <label
                      key={stu.studentId}
                      className="flex items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] px-3 py-2 text-xs cursor-pointer"
                    >
                      <span className="inline-flex items-center gap-2 font-medium">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() =>
                            setSelectedBatchStudentIds((prev) =>
                              prev.includes(stu.studentId)
                                ? prev.filter((id) => id !== stu.studentId)
                                : [...prev, stu.studentId]
                            )
                          }
                        />
                        {stu.fullName}
                      </span>
                      <span className="flex items-center gap-1">
                        <StatusBadge tone={stu.parentLanguage === 'ta' ? 'finalized' : 'neutral'}>
                          {stu.parentLanguage === 'ta' ? 'Tamil' : 'EN'}
                        </StatusBadge>
                        {stu.attendanceStatus && (
                          <StatusBadge
                            tone={stu.attendanceStatus === 'ABSENT' ? 'absent' : 'present'}
                          >
                            {stu.attendanceStatus}
                          </StatusBadge>
                        )}
                      </span>
                    </label>
                  );
                })}
              </div>
            )}
          </div>

          <div className="flex justify-end">
            <button
              type="submit"
              disabled={working || selectedBatchStudentIds.length === 0}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-50"
            >
              <Send className="h-3.5 w-3.5" aria-hidden="true" />
              Send Batch Update to Parents
            </button>
          </div>
        </form>
      )}

      {/* TAB 2: Per-Student Update */}
      {tab === 'student' && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
              Individual Student Session Updates
            </h2>
            <button
              type="button"
              onClick={() =>
                setStudentRows((prev) => [
                  ...prev,
                  {
                    rowKey: makeRowKey(),
                    studentId: '',
                    topics: '',
                    sessionCovered: '',
                    homework: '',
                    tamilTopics: '',
                    tamilSessionCovered: '',
                  },
                ])
              }
              className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold"
            >
              <Plus className="h-3.5 w-3.5" aria-hidden="true" />
              Add Student Row
            </button>
          </div>

          <div className="space-y-3">
            {studentRows.map((row, idx) => {
              const lang = row.studentId ? getStudentLanguage(row.studentId) : 'en';
              return (
                <div
                  key={row.rowKey}
                  className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4 space-y-3"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 flex-1 min-w-[220px]">
                      <select
                        aria-label={`Select student row ${idx + 1}`}
                        value={row.studentId}
                        onChange={(e) =>
                          setStudentRows((prev) =>
                            prev.map((r) =>
                              r.rowKey === row.rowKey ? { ...r, studentId: e.target.value } : r
                            )
                          )
                        }
                        className="w-full max-w-xs rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                      >
                        <option value="">Choose student…</option>
                        {(roster.length > 0
                          ? roster.map((r) => ({ id: r.studentId, name: r.fullName, adm: r.admissionNumber }))
                          : allStudents.map((s) => ({ id: s.id, name: s.fullName, adm: s.admissionNumber }))
                        ).map((s) => (
                          <option key={s.id} value={s.id}>
                            {s.name} (#{s.adm})
                          </option>
                        ))}
                      </select>
                      {row.studentId && (
                        <StatusBadge tone={lang === 'ta' ? 'finalized' : 'neutral'}>
                          {lang === 'ta' ? 'Parent: Tamil' : 'Parent: English'}
                        </StatusBadge>
                      )}
                    </div>
                    {studentRows.length > 1 && (
                      <button
                        type="button"
                        onClick={() =>
                          setStudentRows((prev) => prev.filter((r) => r.rowKey !== row.rowKey))
                        }
                        className="inline-flex items-center gap-1 rounded-md border border-[#FCA5A5] bg-[#FEE2E2] px-2 py-1 text-xs font-semibold text-[#991B1B]"
                      >
                        <Trash2 className="h-3 w-3" aria-hidden="true" />
                        Remove
                      </button>
                    )}
                  </div>

                  <div className="grid gap-3 sm:grid-cols-3">
                    <input
                      type="text"
                      value={row.topics}
                      onChange={(e) =>
                        setStudentRows((prev) =>
                          prev.map((r) =>
                            r.rowKey === row.rowKey ? { ...r, topics: e.target.value } : r
                          )
                        )
                      }
                      placeholder="Topics *"
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                    />
                    <input
                      type="text"
                      value={row.sessionCovered}
                      onChange={(e) =>
                        setStudentRows((prev) =>
                          prev.map((r) =>
                            r.rowKey === row.rowKey ? { ...r, sessionCovered: e.target.value } : r
                          )
                        )
                      }
                      placeholder="Session Covered *"
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                    />
                    <input
                      type="text"
                      value={row.homework}
                      onChange={(e) =>
                        setStudentRows((prev) =>
                          prev.map((r) =>
                            r.rowKey === row.rowKey ? { ...r, homework: e.target.value } : r
                          )
                        )
                      }
                      placeholder="Homework (optional)"
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-sm"
                    />
                  </div>

                  {lang === 'ta' && (
                    <div className="text-[11px] font-medium text-[var(--tf-blue-700)]">
                      Topics &amp; summary will be auto-translated to Tamil when sent.
                    </div>
                  )}
                </div>
              );
            })}
          </div>

          <div className="flex justify-end">
            <button
              type="button"
              disabled={working}
              onClick={() => void handleStudentRowsSubmit(studentRows, 'STUDENT_WISE')}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-50"
            >
              <Send className="h-3.5 w-3.5" aria-hidden="true" />
              Send Student Updates
            </button>
          </div>
        </div>
      )}

      {/* TAB 3: Upload Sheet Image */}
      {tab === 'image' && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                Upload Handwritten Session Sheet Image
              </h2>
              <p className="text-xs text-[var(--tf-text-secondary)]">
                Upload a photo where students wrote their Name, Topics, and Session Covered. Review extracted rows before sending to each parent.
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="file"
                accept="image/*"
                aria-label="Upload session update sheet image"
                onChange={(e) => handleImagePick(e.target.files?.[0] ?? null)}
                className="text-xs"
              />
              <button
                type="button"
                disabled={working || !imageFile}
                onClick={() => void handleExtractImage()}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-3.5 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)] disabled:opacity-50"
              >
                <Camera className="h-3.5 w-3.5" aria-hidden="true" />
                Extract Students &amp; Topics
              </button>
            </div>
          </div>

          {extractionNote && (
            <div className="rounded-lg border border-[var(--tf-blue-200)] bg-[var(--tf-blue-50)] px-3.5 py-2 text-xs text-[var(--tf-navy-900)]">
              {extractionNote}
            </div>
          )}

          {(imagePreviewUrl || extractedRows.length > 0) && (
            <div className="grid gap-5 lg:grid-cols-5">
              {imagePreviewUrl && (
                <div className="lg:col-span-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3">
                  <div className="text-xs font-semibold text-[var(--tf-text-secondary)] mb-2">
                    Uploaded Sheet Preview
                  </div>
                  <img
                    src={imagePreviewUrl}
                    alt="Uploaded session update sheet"
                    className="max-h-[420px] w-full rounded object-contain bg-white"
                  />
                </div>
              )}

              <div className={`${imagePreviewUrl ? 'lg:col-span-3' : 'lg:col-span-5'} space-y-3`}>
                {extractedRows.map((row, idx) => {
                  const lang = row.studentId ? getStudentLanguage(row.studentId) : 'en';
                  return (
                    <div
                      key={row.rowKey}
                      className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3.5 space-y-2.5"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-xs font-mono text-[var(--tf-text-muted)]">
                            #{idx + 1}
                          </span>
                          {row.extractedStudentName && (
                            <span className="text-xs text-[var(--tf-text-secondary)]">
                              OCR: <strong>{row.extractedStudentName}</strong>
                            </span>
                          )}
                          <select
                            aria-label={`Matched student row ${idx + 1}`}
                            value={row.studentId}
                            onChange={(e) =>
                              setExtractedRows((prev) =>
                                prev.map((r) =>
                                  r.rowKey === row.rowKey ? { ...r, studentId: e.target.value } : r
                                )
                              )
                            }
                            className="rounded-md border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold"
                          >
                            <option value="">-- Match Student --</option>
                            {allStudents.map((s) => (
                              <option key={s.id} value={s.id}>
                                {s.fullName} (#{s.admissionNumber})
                              </option>
                            ))}
                          </select>
                          {row.studentId && (
                            <StatusBadge tone={lang === 'ta' ? 'finalized' : 'neutral'}>
                              {lang === 'ta' ? 'Tamil' : 'EN'}
                            </StatusBadge>
                          )}
                        </div>
                        <button
                          type="button"
                          onClick={() =>
                            setExtractedRows((prev) => prev.filter((r) => r.rowKey !== row.rowKey))
                          }
                          className="text-xs text-[#991B1B] hover:underline"
                        >
                          Remove
                        </button>
                      </div>

                      <div className="grid gap-2 sm:grid-cols-2">
                        <input
                          type="text"
                          value={row.topics}
                          onChange={(e) =>
                            setExtractedRows((prev) =>
                              prev.map((r) =>
                                r.rowKey === row.rowKey ? { ...r, topics: e.target.value } : r
                              )
                            )
                          }
                          placeholder="Topics *"
                          className="rounded-md border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                        />
                        <input
                          type="text"
                          value={row.sessionCovered}
                          onChange={(e) =>
                            setExtractedRows((prev) =>
                              prev.map((r) =>
                                r.rowKey === row.rowKey
                                  ? { ...r, sessionCovered: e.target.value }
                                  : r
                              )
                            )
                          }
                          placeholder="Session Covered *"
                          className="rounded-md border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                        />
                      </div>

                      {lang === 'ta' && row.tamilTopics && (
                        <div className="rounded bg-[var(--tf-blue-50)] px-2.5 py-1.5 text-[11px] text-[var(--tf-navy-900)]">
                          <strong>Auto-Tamil Preview:</strong> {row.tamilTopics} — {row.tamilSessionCovered}
                        </div>
                      )}
                    </div>
                  );
                })}

                {extractedRows.length > 0 && (
                  <div className="flex justify-end pt-2">
                    <button
                      type="button"
                      disabled={working}
                      onClick={() => void handleStudentRowsSubmit(extractedRows, 'IMAGE_SHEET')}
                      className="inline-flex items-center gap-1.5 rounded-lg bg-[#166534] px-4 py-2 text-xs font-semibold text-white hover:bg-[#14532D] disabled:opacity-50"
                    >
                      <Send className="h-3.5 w-3.5" aria-hidden="true" />
                      Confirm &amp; Send to Parents
                    </button>
                  </div>
                )}
              </div>
            </div>
          )}
        </div>
      )}

      {/* TAB 4: Recent History */}
      {tab === 'history' && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
          <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
            Recently Dispatched Session Updates
          </h2>
          {recentUpdates.length === 0 ? (
            <p className="text-sm text-[var(--tf-text-muted)]">No session updates sent yet.</p>
          ) : (
            <div className="space-y-3">
              {recentUpdates.map((u) => (
                <div
                  key={u.id}
                  className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-4 space-y-2"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <StatusBadge tone="finalized">{u.mode}</StatusBadge>
                      <span className="font-semibold text-sm text-[var(--tf-navy-900)]">
                        {u.batchName || 'Individual Students'}
                      </span>
                      <span className="font-mono text-xs text-[var(--tf-text-muted)]">
                        {u.updateDate}
                      </span>
                    </div>
                    <div className="flex items-center gap-2 text-xs">
                      <StatusBadge tone="present">{u.sentCount} Sent</StatusBadge>
                      {u.failedCount > 0 && (
                        <StatusBadge tone="absent">{u.failedCount} Failed</StatusBadge>
                      )}
                    </div>
                  </div>
                  <div className="space-y-1 border-t border-[var(--tf-border-subtle)] pt-2 text-xs">
                    {u.entries.map((entry) => (
                      <div key={entry.id} className="flex flex-wrap items-center justify-between gap-2">
                        <span>
                          <strong>{entry.studentName}</strong> — {entry.topics}:{' '}
                          <span className="text-[var(--tf-text-secondary)]">{entry.sessionCovered}</span>
                        </span>
                        <StatusBadge
                          tone={
                            entry.deliveryStatus === 'SENT'
                              ? 'present'
                              : entry.deliveryStatus === 'FAILED'
                                ? 'absent'
                                : 'late'
                          }
                        >
                          {entry.deliveryStatus}
                        </StatusBadge>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
