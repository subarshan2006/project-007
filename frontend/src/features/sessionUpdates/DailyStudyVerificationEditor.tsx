import React, { useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Eye,
  Plus,
  Save,
  Send,
  Trash2,
} from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { Modal } from '../../components/ui/Modal';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type CandidateMatchDto,
  type DailyStudyActivity,
  type DailyStudyInputMethod,
  type ParentMessagePreviewDto,
  type StudentMatchStatus,
} from './sessionUpdatesApi';

export const STUDY_UNITS = [
  'sums',
  'questions',
  'chapters',
  'pages',
  'exercises',
  'topics',
  'problems',
  'worksheets',
  'lessons',
] as const;

export interface StructuredEditableStudentRow {
  rowKey: string;
  studentId: string;
  extractedStudentName?: string;
  matchStatus: StudentMatchStatus;
  ambiguousCandidates?: CandidateMatchDto[];
  confidenceScore?: number | null;
  warnings?: string[];
  activities: DailyStudyActivity[];
  homework: string;
  remarks: string;
  inputMethod: DailyStudyInputMethod;
  topicsOverride?: string;
  coveredOverride?: string;
}

export interface StudentOption {
  id: string;
  name: string;
  admissionNumber: string;
  preferredLanguage: string;
}

interface DailyStudyVerificationEditorProps {
  rows: StructuredEditableStudentRow[];
  onChangeRows: React.Dispatch<React.SetStateAction<StructuredEditableStudentRow[]>>;
  studentOptions: StudentOption[];
  studentSearch: string;
  working: boolean;
  emptyLabel: string;
  onSaveDraft: (rows: StructuredEditableStudentRow[]) => void;
  onConfirmAndSend: (rows: StructuredEditableStudentRow[]) => void;
  onPreviewMessages: (rows: StructuredEditableStudentRow[]) => Promise<ParentMessagePreviewDto[]>;
}

export function makeEmptyActivity(subject = 'Mathematics'): DailyStudyActivity {
  return {
    subject,
    topic: '',
    quantity: null,
    unit: 'sums',
    correctAnswers: null,
    assignedQuantity: null,
    pendingWork: null,
    homework: null,
  };
}

export function makeEmptyStudentRow(
  inputMethod: DailyStudyInputMethod = 'MANUAL'
): StructuredEditableStudentRow {
  return {
    rowKey: `${Date.now()}-${Math.random().toString(16).slice(2, 8)}`,
    studentId: '',
    matchStatus: 'UNMATCHED',
    activities: [makeEmptyActivity()],
    homework: '',
    remarks: '',
    inputMethod,
  };
}

export function DailyStudyVerificationEditor({
  rows,
  onChangeRows,
  studentOptions,
  studentSearch,
  working,
  emptyLabel,
  onSaveDraft,
  onConfirmAndSend,
  onPreviewMessages,
}: DailyStudyVerificationEditorProps) {
  const [previews, setPreviews] = useState<ParentMessagePreviewDto[] | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);

  const visibleRows = rows.filter((row) => {
    if (!studentSearch.trim()) return true;
    const q = studentSearch.trim().toLowerCase();
    const stu = studentOptions.find((s) => s.id === row.studentId);
    const haystack = [
      row.extractedStudentName,
      stu?.name,
      stu?.admissionNumber,
      ...row.activities.map((a) => `${a.subject} ${a.topic}`),
    ]
      .filter(Boolean)
      .join(' ')
      .toLowerCase();
    return haystack.includes(q);
  });

  const unresolvedCount = rows.filter((r) => !r.studentId).length;
  const readyCount = rows.filter(
    (r) =>
      r.studentId &&
      r.activities.some((a) => a.subject.trim() && (a.topic.trim() || a.quantity != null))
  ).length;

  const updateRow = (
    rowKey: string,
    updater: (row: StructuredEditableStudentRow) => StructuredEditableStudentRow
  ) => {
    onChangeRows((prev) => prev.map((r) => (r.rowKey === rowKey ? updater(r) : r)));
  };

  const handleStudentSelect = (rowKey: string, studentId: string) => {
    updateRow(rowKey, (r) => ({
      ...r,
      studentId,
      matchStatus: studentId ? 'MATCHED' : 'UNMATCHED',
      warnings: studentId ? [] : r.warnings,
    }));
  };

  const handleActivityChange = (
    rowKey: string,
    actIdx: number,
    patch: Partial<DailyStudyActivity>
  ) => {
    updateRow(rowKey, (r) => ({
      ...r,
      activities: r.activities.map((a, idx) => (idx === actIdx ? { ...a, ...patch } : a)),
    }));
  };

  const handleOpenPreview = async () => {
    const valid = rows.filter((r) => r.studentId);
    if (valid.length === 0) return;
    setPreviewLoading(true);
    try {
      const list = await onPreviewMessages(valid);
      setPreviews(list);
    } finally {
      setPreviewLoading(false);
    }
  };

  if (rows.length === 0) {
    return (
      <div className="rounded-xl border border-dashed border-[var(--tf-border-input)] bg-slate-50/70 p-6 text-center space-y-3">
        <p className="text-sm text-[var(--tf-text-secondary)]">{emptyLabel}</p>
        <Button
          variant="secondary"
          size="sm"
          leftIcon={<Plus className="h-3.5 w-3.5" />}
          onClick={() => onChangeRows([makeEmptyStudentRow('MANUAL')])}
        >
          Add Manual Student Entry
        </Button>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {/* Status Strip */}
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3.5 py-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-semibold text-slate-800">
            Review Structured Records ({rows.length})
          </span>
          <StatusBadge tone="present">{readyCount} Ready</StatusBadge>
          {unresolvedCount > 0 && (
            <StatusBadge tone="late">{unresolvedCount} Need Student Match</StatusBadge>
          )}
        </div>
        <Button
          variant="secondary"
          size="sm"
          leftIcon={<Plus className="h-3.5 w-3.5" />}
          onClick={() => onChangeRows((prev) => [...prev, makeEmptyStudentRow(rows[0]?.inputMethod ?? 'MANUAL')])}
        >
          Add Student Record
        </Button>
      </div>

      {/* Student Verification Cards */}
      <div className="space-y-3">
        {visibleRows.map((row, idx) => {
          const matchedOption = studentOptions.find((s) => s.id === row.studentId);
          const lang = matchedOption?.preferredLanguage ?? 'en';
          const isUnresolved = !row.studentId;

          return (
            <div
              key={row.rowKey}
              className={`rounded-xl border p-4 space-y-3 transition ${
                isUnresolved
                  ? 'border-amber-300 bg-amber-50/50'
                  : 'border-slate-200 bg-white'
              }`}
            >
              {/* Student Match Header */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2 flex-1 min-w-[240px]">
                  <span className="text-xs font-mono text-slate-500">#{idx + 1}</span>
                  {row.extractedStudentName && (
                    <span className="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-700">
                      Detected: <strong>{row.extractedStudentName}</strong>
                    </span>
                  )}
                  <select
                    aria-label={`Matched student row ${idx + 1}`}
                    value={row.studentId}
                    onChange={(e) => handleStudentSelect(row.rowKey, e.target.value)}
                    className={`rounded-lg border px-2.5 py-1.5 text-xs font-semibold bg-white min-w-[200px] ${
                      isUnresolved ? 'border-amber-400 ring-1 ring-amber-300' : 'border-slate-300'
                    }`}
                  >
                    <option value="">-- Select Authorised Student --</option>
                    {studentOptions.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.name} (#{s.admissionNumber})
                      </option>
                    ))}
                  </select>

                  {row.matchStatus === 'MATCHED' && row.studentId && (
                    <StatusBadge tone="present">
                      <CheckCircle2 className="h-3 w-3 mr-1 inline" />
                      Verified Match
                    </StatusBadge>
                  )}
                  {row.matchStatus === 'AMBIGUOUS' && !row.studentId && (
                    <StatusBadge tone="late">
                      <AlertTriangle className="h-3 w-3 mr-1 inline" />
                      Similar Names Found
                    </StatusBadge>
                  )}
                  {row.matchStatus === 'UNMATCHED' && !row.studentId && (
                    <StatusBadge tone="absent">Unmatched Name</StatusBadge>
                  )}
                  {row.studentId && (
                    <StatusBadge tone={lang === 'ta' ? 'finalized' : 'neutral'}>
                      {lang === 'ta' ? 'Parent: Tamil' : lang === 'tanglish' ? 'Parent: Tanglish' : 'Parent: English'}
                    </StatusBadge>
                  )}
                </div>

                <button
                  type="button"
                  aria-label={`Remove student row ${idx + 1}`}
                  onClick={() => onChangeRows((prev) => prev.filter((r) => r.rowKey !== row.rowKey))}
                  className="inline-flex items-center gap-1 rounded-lg border border-red-200 bg-red-50 px-2.5 py-1 text-xs font-medium text-red-700 hover:bg-red-100"
                >
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                  Delete
                </button>
              </div>

              {/* Ambiguous quick-pick chips */}
              {!row.studentId && row.ambiguousCandidates && row.ambiguousCandidates.length > 0 && (
                <div className="flex flex-wrap items-center gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs">
                  <span className="font-semibold text-amber-900">Did you mean:</span>
                  {row.ambiguousCandidates.map((cand) => (
                    <button
                      key={cand.studentId}
                      type="button"
                      onClick={() => handleStudentSelect(row.rowKey, cand.studentId)}
                      className="rounded-md border border-amber-300 bg-white px-2.5 py-1 font-semibold text-amber-900 hover:bg-amber-100"
                    >
                      {cand.fullName} (#{cand.admissionNumber})
                    </button>
                  ))}
                </div>
              )}

              {/* Activities Table */}
              <div className="space-y-2">
                {row.activities.map((act, actIdx) => (
                  <div
                    key={`${row.rowKey}-act-${actIdx}`}
                    className="grid gap-2 sm:grid-cols-12 items-center rounded-lg border border-slate-200 bg-slate-50/60 p-2.5"
                  >
                    <div className="sm:col-span-3">
                      <label className="block text-[10px] font-semibold uppercase text-slate-500">
                        Subject *
                      </label>
                      <input
                        type="text"
                        aria-label={`Row ${idx + 1} activity ${actIdx + 1} subject`}
                        value={act.subject}
                        onChange={(e) => handleActivityChange(row.rowKey, actIdx, { subject: e.target.value })}
                        placeholder="e.g., Mathematics"
                        className="mt-0.5 w-full rounded border border-slate-300 bg-white px-2 py-1 text-xs"
                      />
                    </div>
                    <div className="sm:col-span-3">
                      <label className="block text-[10px] font-semibold uppercase text-slate-500">
                        Topic *
                      </label>
                      <input
                        type="text"
                        aria-label={`Row ${idx + 1} activity ${actIdx + 1} topic`}
                        value={act.topic}
                        onChange={(e) => handleActivityChange(row.rowKey, actIdx, { topic: e.target.value })}
                        placeholder="e.g., Algebra"
                        className="mt-0.5 w-full rounded border border-slate-300 bg-white px-2 py-1 text-xs"
                      />
                    </div>
                    <div className="sm:col-span-2">
                      <label className="block text-[10px] font-semibold uppercase text-slate-500">
                        Completed Qty
                      </label>
                      <input
                        type="number"
                        min={0}
                        aria-label={`Row ${idx + 1} activity ${actIdx + 1} quantity`}
                        value={act.quantity ?? ''}
                        onChange={(e) =>
                          handleActivityChange(row.rowKey, actIdx, {
                            quantity: e.target.value === '' ? null : Number(e.target.value),
                          })
                        }
                        placeholder="e.g., 20"
                        className="mt-0.5 w-full rounded border border-slate-300 bg-white px-2 py-1 text-xs font-mono"
                      />
                    </div>
                    <div className="sm:col-span-2">
                      <label className="block text-[10px] font-semibold uppercase text-slate-500">
                        Unit
                      </label>
                      <input
                        list="daily-study-units"
                        aria-label={`Row ${idx + 1} activity ${actIdx + 1} unit`}
                        value={act.unit ?? ''}
                        onChange={(e) => handleActivityChange(row.rowKey, actIdx, { unit: e.target.value || null })}
                        placeholder="sums"
                        className="mt-0.5 w-full rounded border border-slate-300 bg-white px-2 py-1 text-xs"
                      />
                    </div>
                    <div className="sm:col-span-2 flex items-end gap-1.5">
                      <div className="flex-1">
                        <label className="block text-[10px] font-semibold uppercase text-slate-500">
                          Correct (opt)
                        </label>
                        <input
                          type="number"
                          min={0}
                          aria-label={`Row ${idx + 1} activity ${actIdx + 1} correct`}
                          value={act.correctAnswers ?? ''}
                          onChange={(e) =>
                            handleActivityChange(row.rowKey, actIdx, {
                              correctAnswers: e.target.value === '' ? null : Number(e.target.value),
                            })
                          }
                          placeholder="—"
                          className="mt-0.5 w-full rounded border border-slate-300 bg-white px-2 py-1 text-xs font-mono"
                        />
                      </div>
                      {row.activities.length > 1 && (
                        <button
                          type="button"
                          aria-label={`Remove activity ${actIdx + 1}`}
                          onClick={() =>
                            updateRow(row.rowKey, (r) => ({
                              ...r,
                              activities: r.activities.filter((_, i) => i !== actIdx),
                            }))
                          }
                          className="mb-0.5 rounded border border-slate-300 bg-white p-1 text-slate-500 hover:text-red-600"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                ))}

                <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() =>
                      updateRow(row.rowKey, (r) => ({
                        ...r,
                        activities: [
                          ...r.activities,
                          makeEmptyActivity(r.activities[r.activities.length - 1]?.subject || 'Mathematics'),
                        ],
                      }))
                    }
                    className="inline-flex items-center gap-1 text-xs font-semibold text-indigo-600 hover:text-indigo-700"
                  >
                    <Plus className="h-3.5 w-3.5" />
                    Add Subject / Topic Activity
                  </button>
                </div>
              </div>

              {/* Homework & Remarks */}
              <div className="grid gap-2.5 sm:grid-cols-2">
                <input
                  type="text"
                  aria-label={`Row ${idx + 1} homework`}
                  value={row.homework}
                  onChange={(e) => updateRow(row.rowKey, (r) => ({ ...r, homework: e.target.value }))}
                  placeholder="Homework assigned (optional)"
                  className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs"
                />
                <input
                  type="text"
                  aria-label={`Row ${idx + 1} remarks`}
                  value={row.remarks}
                  onChange={(e) => updateRow(row.rowKey, (r) => ({ ...r, remarks: e.target.value }))}
                  placeholder="Tutor remarks (e.g., Good progress today)"
                  className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs"
                />
              </div>
            </div>
          );
        })}
      </div>

      <datalist id="daily-study-units">
        {STUDY_UNITS.map((u) => (
          <option key={u} value={u} />
        ))}
      </datalist>

      {/* Sticky / Bottom Action Bar */}
      <div className="sticky bottom-2 z-10 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-white/95 backdrop-blur px-4 py-3 shadow-sm">
        <div className="text-xs text-slate-600">
          {unresolvedCount > 0 ? (
            <span className="font-semibold text-amber-700">
              Match all {unresolvedCount} unresolved student(s) before sending to parents.
            </span>
          ) : (
            <span>
              All <strong>{readyCount}</strong> verified record(s) ready. Each parent receives only their own child&apos;s update.
            </span>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="secondary"
            size="sm"
            loading={previewLoading}
            disabled={working || readyCount === 0}
            leftIcon={<Eye className="h-3.5 w-3.5" />}
            onClick={() => void handleOpenPreview()}
          >
            Preview Parent WhatsApp
          </Button>
          <Button
            variant="secondary"
            size="sm"
            loading={working}
            disabled={working || unresolvedCount > 0 || readyCount === 0}
            leftIcon={<Save className="h-3.5 w-3.5" />}
            onClick={() => onSaveDraft(rows)}
          >
            Save Draft
          </Button>
          <Button
            variant="primary"
            size="sm"
            loading={working}
            disabled={working || unresolvedCount > 0 || readyCount === 0}
            leftIcon={<Send className="h-3.5 w-3.5" />}
            onClick={() => onConfirmAndSend(rows)}
          >
            Confirm &amp; Send to Parents
          </Button>
        </div>
      </div>

      {/* Exact Parent WhatsApp Message Preview Modal */}
      <Modal
        open={previews !== null}
        onClose={() => setPreviews(null)}
        title="Parent WhatsApp Message Preview"
        description="Review the exact individualized update each parent will receive before dispatching."
        maxWidth="max-w-2xl"
      >
        <div className="space-y-3 max-h-[60vh] overflow-y-auto pr-1">
          {previews?.map((p, i) => (
            <div
              key={`${p.studentId ?? 'stu'}-${i}`}
              className="rounded-lg border border-emerald-200 bg-emerald-50/40 p-3.5 space-y-2"
            >
              <div className="flex items-center justify-between gap-2 text-xs">
                <strong className="text-slate-900">{p.studentName}</strong>
                <StatusBadge tone="present">
                  Language: {p.preferredLanguage.toUpperCase()}
                </StatusBadge>
              </div>
              <pre className="whitespace-pre-wrap font-sans text-xs text-slate-800 rounded bg-white border border-slate-200 p-3">
                {p.messageText}
              </pre>
            </div>
          ))}
        </div>
      </Modal>
    </div>
  );
}
