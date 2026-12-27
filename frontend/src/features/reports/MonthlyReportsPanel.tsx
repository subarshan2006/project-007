import { useState } from 'react';
import { Download, Eye, Send, Sparkles } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type MonthlyReportPreviewDto,
  downloadMonthlyReportPdf,
  generateBatchMonthlyReports,
  previewMonthlyReport,
  sendMonthlyReportWhatsApp,
} from './monthlyReportsApi';

interface MonthlyReportsPanelProps {
  studentOptions: Array<{ id: string; fullName: string; admissionNumber?: string }>;
  batchOptions: Array<{ id: string; name: string }>;
  fixedStudentId?: string;
}

export function MonthlyReportsPanel({
  studentOptions,
  batchOptions,
  fixedStudentId,
}: MonthlyReportsPanelProps) {
  const [month, setMonth] = useState(() => new Date().toISOString().slice(0, 7));
  const [studentId, setStudentId] = useState(fixedStudentId || studentOptions[0]?.id || '');
  const [batchId, setBatchId] = useState(batchOptions[0]?.id || '');
  const [remarks, setRemarks] = useState('');
  const [goals, setGoals] = useState('');
  const [preview, setPreview] = useState<MonthlyReportPreviewDto | null>(null);
  const [batchGenerated, setBatchGenerated] = useState<MonthlyReportPreviewDto[] | null>(null);
  const [working, setWorking] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  const effectiveStudentId = fixedStudentId || studentId || studentOptions[0]?.id || '';

  const handlePreview = async () => {
    if (!effectiveStudentId) return;
    setWorking(true);
    setNotice(null);
    try {
      const res = await previewMonthlyReport({
        studentId: effectiveStudentId,
        month,
        tutorRemarks: remarks || undefined,
        nextMonthGoals: goals || undefined,
      });
      setPreview(res);
      if (!remarks && res.tutorRemarks) setRemarks(res.tutorRemarks);
      if (!goals && res.nextMonthGoals) setGoals(res.nextMonthGoals);
    } finally {
      setWorking(false);
    }
  };

  const handleDownloadPdf = async () => {
    if (!effectiveStudentId) return;
    setWorking(true);
    try {
      const { blob, filename } = await downloadMonthlyReportPdf({
        studentId: effectiveStudentId,
        month,
        tutorRemarks: remarks || undefined,
        nextMonthGoals: goals || undefined,
      });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename ?? `monthly-report-${month}.pdf`;
      a.click();
      URL.revokeObjectURL(url);
    } finally {
      setWorking(false);
    }
  };

  const handleSendWhatsApp = async () => {
    if (!effectiveStudentId) return;
    setWorking(true);
    setNotice(null);
    try {
      const updated = await sendMonthlyReportWhatsApp(effectiveStudentId, month);
      setPreview(updated);
      setNotice(`Monthly report delivery status for ${updated.studentName}: ${updated.deliveryStatus}.`);
    } finally {
      setWorking(false);
    }
  };

  const handleBatchGenerate = async () => {
    if (!batchId) return;
    setWorking(true);
    setNotice(null);
    try {
      const res = await generateBatchMonthlyReports({
        batchId,
        reportingMonth: month,
        tutorRemarks: remarks || undefined,
        nextMonthGoals: goals || undefined,
        sendWhatsApp: false,
      });
      setBatchGenerated(res);
      setNotice(`Generated verified monthly reports for ${res.length} student(s).`);
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="text-base font-semibold text-slate-900">
            Monthly Student Academic PDF Reports
          </h2>
          <p className="text-xs text-slate-500">
            Generated solely from verified attendance, daily study units, homework, and exam marks. Supports Tamil &amp; English PDF rendering.
          </p>
        </div>
        <input
          type="month"
          aria-label="Reporting month"
          value={month}
          onChange={(e) => setMonth(e.target.value)}
          className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 font-mono text-xs"
        />
      </div>

      {notice && (
        <div role="alert" className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-xs text-emerald-800">
          {notice}
        </div>
      )}

      <div className="grid gap-3 sm:grid-cols-2">
        {!fixedStudentId && (
          <div>
            <label className="block text-xs font-semibold mb-1">Student</label>
            <select
              aria-label="Monthly report student"
              value={effectiveStudentId}
              onChange={(e) => setStudentId(e.target.value)}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-xs"
            >
              {studentOptions.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.fullName} {s.admissionNumber ? `(#${s.admissionNumber})` : ''}
                </option>
              ))}
            </select>
          </div>
        )}
        {!fixedStudentId && batchOptions.length > 0 && (
          <div>
            <label className="block text-xs font-semibold mb-1">Batch (for Batch Generation)</label>
            <div className="flex gap-2">
              <select
                value={batchId}
                onChange={(e) => setBatchId(e.target.value)}
                className="flex-1 rounded-lg border border-slate-300 px-3 py-2 text-xs"
              >
                {batchOptions.map((b) => (
                  <option key={b.id} value={b.id}>{b.name}</option>
                ))}
              </select>
              <Button variant="secondary" size="sm" loading={working} leftIcon={<Sparkles className="h-3.5 w-3.5" />} onClick={() => void handleBatchGenerate()}>
                Generate Batch
              </Button>
            </div>
          </div>
        )}
      </div>

      <div className="grid gap-3 sm:grid-cols-2 text-xs">
        <div>
          <label className="block font-semibold mb-1">Tutor Remarks</label>
          <textarea
            rows={2}
            value={remarks}
            onChange={(e) => setRemarks(e.target.value)}
            placeholder="Factual tutor summary for the month..."
            className="w-full rounded-lg border border-slate-300 px-3 py-2"
          />
        </div>
        <div>
          <label className="block font-semibold mb-1">Next Month Academic Goals</label>
          <textarea
            rows={2}
            value={goals}
            onChange={(e) => setGoals(e.target.value)}
            placeholder="Chapters/practice targets for next month..."
            className="w-full rounded-lg border border-slate-300 px-3 py-2"
          />
        </div>
      </div>

      <div className="flex flex-wrap gap-2">
        <Button variant="secondary" size="sm" loading={working} leftIcon={<Eye className="h-3.5 w-3.5" />} onClick={() => void handlePreview()}>
          Preview Report
        </Button>
        <Button variant="primary" size="sm" loading={working} leftIcon={<Download className="h-3.5 w-3.5" />} onClick={() => void handleDownloadPdf()}>
          Download Branded PDF
        </Button>
        <Button variant="secondary" size="sm" loading={working} leftIcon={<Send className="h-3.5 w-3.5" />} onClick={() => void handleSendWhatsApp()}>
          Send via WhatsApp
        </Button>
      </div>

      {preview && (
        <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 space-y-3 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <strong className="text-sm text-slate-900">{preview.studentName}</strong> • {preview.reportingMonth}
              <span className="ml-2 text-slate-500">({preview.batchName})</span>
            </div>
            <div className="flex items-center gap-2">
              <StatusBadge tone="finalized">Language: {preview.preferredLanguage.toUpperCase()}</StatusBadge>
              <StatusBadge tone={preview.deliveryStatus === 'SENT' ? 'present' : 'neutral'}>
                {preview.deliveryStatus}
              </StatusBadge>
            </div>
          </div>
          <div className="grid gap-2 sm:grid-cols-3">
            <div className="rounded bg-white border border-slate-200 p-2.5">
              Attendance: <strong>{preview.presentDays}/{preview.totalScheduledClasses}</strong> ({preview.attendancePercentage}%)
            </div>
            <div className="rounded bg-white border border-slate-200 p-2.5">
              Homework Done: <strong>{preview.homeworkCompleted}</strong> • Pending: <strong>{preview.homeworkPending}</strong>
            </div>
            <div className="rounded bg-white border border-slate-200 p-2.5">
              Units Logged:{' '}
              {Object.keys(preview.unitTotals).length === 0
                ? 'None'
                : Object.entries(preview.unitTotals).map(([u, v]) => `${v} ${u}`).join(', ')}
            </div>
          </div>
          {preview.examSummaries.length > 0 && (
            <div>
              <strong>Examinations:</strong> {preview.examSummaries.join(' | ')}
            </div>
          )}
        </div>
      )}

      {batchGenerated && batchGenerated.length > 0 && (
        <div className="rounded-lg border border-slate-200 p-3 text-xs space-y-1">
          <strong>Batch Report Generation Summary ({batchGenerated.length} students):</strong>
          {batchGenerated.map((b) => (
            <div key={b.studentId} className="flex justify-between">
              <span>{b.studentName} (#{b.admissionNumber})</span>
              <span className="font-mono">{b.attendancePercentage}% attendance • {b.deliveryStatus}</span>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
