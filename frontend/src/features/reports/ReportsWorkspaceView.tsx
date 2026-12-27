import { useEffect, useMemo, useState } from 'react';
import {
  BarChart3,
  Building2,
  CalendarDays,
  CheckCircle2,
  Clock,
  Download,
  FileSpreadsheet,
  FileText,
  RefreshCw,
  UserCheck,
  Wallet,
} from 'lucide-react';
import { useAuth } from '../../shared/auth/AuthContext';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import { ApiError } from '../../shared/api/apiClient';
import {
  type BatchOption,
  type CentreAdminReport,
  createReportJob,
  type DailyAttendanceReport,
  downloadDirectReport,
  downloadReportJob,
  type ExportFormat,
  type FinanceReport,
  getCentreAdminReport,
  getDailyAttendanceReport,
  getFinanceReport,
  getMonthlyAttendanceReport,
  getStudentIndividualReport,
  listReportBatchOptions,
  listReportJobs,
  listReportStudentOptions,
  type MonthlyAttendanceReport,
  type ReportJobDto,
  type ReportType,
  type StudentIndividualReport,
  type StudentOption,
} from './reportsApi';
import { MonthlyReportsPanel } from './MonthlyReportsPanel';

type ReportTab = ReportType | 'SNAPSHOT_JOBS' | 'MONTHLY_ACADEMIC';

function todayIso(): string {
  return new Date().toISOString().slice(0, 10);
}

function currentMonthIso(): string {
  return new Date().toISOString().slice(0, 7);
}

function monthStartIso(): string {
  const now = new Date();
  return `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}-01`;
}

function formatMoney(currency: string, amount: number): string {
  return `${currency} ${amount.toFixed(2)}`;
}

function triggerBlobDownload(blob: Blob, fallbackName: string): void {
  if (typeof URL === 'undefined' || typeof URL.createObjectURL !== 'function') {
    return;
  }
  const objectUrl = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = objectUrl;
  anchor.download = fallbackName;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(objectUrl);
}

function jobStatusBadge(status: ReportJobDto['status']): string {
  switch (status) {
    case 'COMPLETED':
      return 'bg-emerald-50 text-emerald-700 border-emerald-200';
    case 'FAILED':
      return 'bg-rose-50 text-rose-700 border-rose-200';
    case 'PROCESSING':
      return 'bg-sky-50 text-sky-700 border-sky-200';
    default:
      return 'bg-amber-50 text-amber-800 border-amber-200';
  }
}

export function ReportsWorkspaceView() {
  const { centre, hasPermission } = useAuth();
  const { mode } = useWorkspaceMode();

  const canViewAll = mode === 'admin' && hasPermission('REPORTS_VIEW_ALL');
  const scopeParam = canViewAll ? 'ALL' : 'ASSIGNED';

  const [activeTab, setActiveTab] = useState<ReportTab>('DAILY_ATTENDANCE');
  const [dateFilter, setDateFilter] = useState<string>(todayIso);
  const [monthFilter, setMonthFilter] = useState<string>(currentMonthIso);
  const [fromDate, setFromDate] = useState<string>(monthStartIso);
  const [toDate, setToDate] = useState<string>(todayIso);
  const [selectedBatchId, setSelectedBatchId] = useState<string>('');
  const [selectedStudentId, setSelectedStudentId] = useState<string>('');

  const [batchOptions, setBatchOptions] = useState<BatchOption[]>([]);
  const [studentOptions, setStudentOptions] = useState<StudentOption[]>([]);

  const [dailyReport, setDailyReport] = useState<DailyAttendanceReport | null>(null);
  const [monthlyReport, setMonthlyReport] = useState<MonthlyAttendanceReport | null>(null);
  const [financeReport, setFinanceReport] = useState<FinanceReport | null>(null);
  const [centreReport, setCentreReport] = useState<CentreAdminReport | null>(null);
  const [studentReport, setStudentReport] = useState<StudentIndividualReport | null>(null);
  const [jobs, setJobs] = useState<ReportJobDto[]>([]);

  const [loading, setLoading] = useState<boolean>(false);
  const [exportingFormat, setExportingFormat] = useState<ExportFormat | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const tabs = useMemo(
    () =>
      [
        { id: 'DAILY_ATTENDANCE' as const, label: 'Daily Attendance', icon: CalendarDays, visible: true },
        { id: 'MONTHLY_ATTENDANCE' as const, label: 'Monthly Attendance', icon: BarChart3, visible: true },
        { id: 'FINANCE' as const, label: 'Finance & Reconciliation', icon: Wallet, visible: canViewAll },
        { id: 'CENTRE_ADMIN' as const, label: 'Centre Administration', icon: Building2, visible: canViewAll },
        { id: 'STUDENT_INDIVIDUAL' as const, label: 'Student Report', icon: UserCheck, visible: true },
        { id: 'MONTHLY_ACADEMIC' as const, label: 'Monthly PDF Reports', icon: FileText, visible: true },
        { id: 'SNAPSHOT_JOBS' as const, label: 'Snapshot Exports', icon: Clock, visible: true },
      ].filter((t) => t.visible),
    [canViewAll]
  );

  useEffect(() => {
    if (!tabs.some((tab) => tab.id === activeTab)) {
      setActiveTab('DAILY_ATTENDANCE');
    }
  }, [tabs, activeTab]);

  useEffect(() => {
    let active = true;
    Promise.all([listReportBatchOptions(), listReportStudentOptions()])
      .then(([batches, students]) => {
        if (!active) return;
        setBatchOptions(batches);
        setStudentOptions(students);
        if (students.length > 0) {
          setSelectedStudentId((prev) => prev || students[0].id);
        }
      })
      .catch(() => {
        // Filter dropdown options are best-effort; main report surface displays actionable errors
      });
    return () => {
      active = false;
    };
  }, [mode]);

  const loadActiveTabData = async () => {
    setLoading(true);
    setErrorMessage(null);
    try {
      if (activeTab === 'DAILY_ATTENDANCE') {
        const res = await getDailyAttendanceReport({
          date: dateFilter,
          batchId: selectedBatchId || undefined,
          scope: scopeParam,
        });
        setDailyReport(res);
      } else if (activeTab === 'MONTHLY_ATTENDANCE') {
        const res = await getMonthlyAttendanceReport({
          month: monthFilter,
          batchId: selectedBatchId || undefined,
          scope: scopeParam,
        });
        setMonthlyReport(res);
      } else if (activeTab === 'FINANCE' && canViewAll) {
        const res = await getFinanceReport({ fromDate, toDate });
        setFinanceReport(res);
      } else if (activeTab === 'CENTRE_ADMIN' && canViewAll) {
        const res = await getCentreAdminReport({ fromDate, toDate });
        setCentreReport(res);
      } else if (activeTab === 'STUDENT_INDIVIDUAL') {
        if (!selectedStudentId) {
          setStudentReport(null);
        } else {
          const res = await getStudentIndividualReport(selectedStudentId, {
            fromDate,
            toDate,
            scope: scopeParam,
          });
          setStudentReport(res);
        }
      } else if (activeTab === 'SNAPSHOT_JOBS') {
        const list = await listReportJobs();
        setJobs(list);
      }
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to load report data.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadActiveTabData();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeTab, dateFilter, monthFilter, fromDate, toDate, selectedBatchId, selectedStudentId, mode]);

  const activeExportType: ReportType =
    activeTab === 'SNAPSHOT_JOBS' || activeTab === 'MONTHLY_ACADEMIC'
      ? (canViewAll ? 'FINANCE' : 'DAILY_ATTENDANCE')
      : activeTab;

  const currentParams = () => ({
    date: dateFilter,
    month: monthFilter,
    fromDate,
    toDate,
    batchId: selectedBatchId || undefined,
    studentId: selectedStudentId || undefined,
    scope: scopeParam,
  });

  const handleDirectExport = async (format: ExportFormat) => {
    setExportingFormat(format);
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const { blob, filename } = await downloadDirectReport(activeExportType, format, currentParams());
      const resolvedName =
        filename ?? `${activeExportType.toLowerCase()}-report.${format.toLowerCase()}`;
      triggerBlobDownload(blob, resolvedName);
      setStatusMessage(`Exported ${resolvedName} cleanly.`);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Export download failed.');
    } finally {
      setExportingFormat(null);
    }
  };

  const handleQueueSnapshotJob = async (format: ExportFormat) => {
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const job = await createReportJob({
        reportType: activeExportType,
        exportFormat: format,
        ...currentParams(),
        runSynchronously: false,
      });
      setStatusMessage(`Queued ${job.reportType} ${job.exportFormat} snapshot job.`);
      setActiveTab('SNAPSHOT_JOBS');
      const updated = await listReportJobs();
      setJobs(updated);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to queue snapshot job.');
    }
  };

  const handleDownloadJobArtifact = async (job: ReportJobDto) => {
    try {
      const { blob, filename } = await downloadReportJob(job.id);
      triggerBlobDownload(
        blob,
        filename ?? `${job.reportType.toLowerCase()}-${job.id.slice(0, 8)}.${job.exportFormat.toLowerCase()}`
      );
      setStatusMessage(`Downloaded snapshot artifact (${job.exportFormat}).`);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Snapshot download failed.');
    }
  };

  return (
    <div className="space-y-6">
      {/* Header Band */}
      <section className="rounded-2xl bg-[var(--tf-navy-900)] text-white p-6 shadow-sm">
        <div className="flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full bg-white/10 px-3 py-1 text-xs font-medium text-[var(--tf-blue-100)]">
              <span>{mode === 'admin' ? 'Admin Analytics & Compliance' : 'Tutor Batch Reports'}</span>
              <span>•</span>
              <span>{centre?.timezone ?? 'UTC'}</span>
            </div>
            <h1 className="mt-2 text-2xl font-bold tracking-tight">Reports & Branded Exports</h1>
            <p className="mt-1 text-sm text-[var(--tf-blue-200)]">
              Reconcilable attendance, billing ledger, centre KPIs, and formula-safe PDF / Excel exports for{' '}
              <span className="font-semibold text-white">{centre?.name}</span>.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => void handleDirectExport('PDF')}
              disabled={exportingFormat !== null}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] hover:bg-[var(--tf-blue-700)] px-3.5 py-2 text-xs font-semibold text-white disabled:opacity-60"
            >
              <FileText className="h-4 w-4" aria-hidden="true" />
              {exportingFormat === 'PDF' ? 'Generating PDF…' : 'Download PDF'}
            </button>
            <button
              type="button"
              onClick={() => void handleDirectExport('XLSX')}
              disabled={exportingFormat !== null}
              className="inline-flex items-center gap-1.5 rounded-lg bg-white/10 hover:bg-white/20 px-3.5 py-2 text-xs font-semibold text-white disabled:opacity-60"
            >
              <FileSpreadsheet className="h-4 w-4" aria-hidden="true" />
              {exportingFormat === 'XLSX' ? 'Generating Excel…' : 'Download Excel'}
            </button>
            <button
              type="button"
              onClick={() => void handleDirectExport('CSV')}
              disabled={exportingFormat !== null}
              className="inline-flex items-center gap-1.5 rounded-lg bg-white/10 hover:bg-white/20 px-3.5 py-2 text-xs font-semibold text-white disabled:opacity-60"
            >
              <Download className="h-4 w-4" aria-hidden="true" />
              Download CSV
            </button>
            <button
              type="button"
              onClick={() => void handleQueueSnapshotJob('XLSX')}
              className="inline-flex items-center gap-1.5 rounded-lg border border-white/25 px-3.5 py-2 text-xs font-semibold text-white hover:bg-white/10"
            >
              <Clock className="h-4 w-4" aria-hidden="true" />
              Queue Snapshot Job
            </button>
          </div>
        </div>
      </section>

      {/* Tabs + Parameter Filters */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 space-y-4">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Report categories">
          {tabs.map((tab) => {
            const Icon = tab.icon;
            const selected = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={selected}
                onClick={() => setActiveTab(tab.id)}
                className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-semibold transition-colors ${
                  selected
                    ? 'bg-[var(--tf-mode-primary)] text-white shadow-sm'
                    : 'bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] hover:bg-[var(--tf-blue-100)]'
                }`}
              >
                <Icon className="h-4 w-4" aria-hidden="true" />
                {tab.label}
              </button>
            );
          })}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 pt-2 border-t border-[var(--tf-border-subtle)]">
          {activeTab === 'DAILY_ATTENDANCE' && (
            <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
              Report Date
              <input
                type="date"
                aria-label="Report Date"
                value={dateFilter}
                onChange={(e) => setDateFilter(e.target.value)}
                className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm text-[var(--tf-text-primary)]"
              />
            </label>
          )}

          {activeTab === 'MONTHLY_ATTENDANCE' && (
            <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
              Billing / Attendance Month
              <input
                type="month"
                aria-label="Attendance Month"
                value={monthFilter}
                onChange={(e) => setMonthFilter(e.target.value)}
                className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm text-[var(--tf-text-primary)]"
              />
            </label>
          )}

          {(activeTab === 'FINANCE' || activeTab === 'CENTRE_ADMIN' || activeTab === 'STUDENT_INDIVIDUAL') && (
            <>
              <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                From Date
                <input
                  type="date"
                  aria-label="From Date"
                  value={fromDate}
                  onChange={(e) => setFromDate(e.target.value)}
                  className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm text-[var(--tf-text-primary)]"
                />
              </label>
              <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                To Date
                <input
                  type="date"
                  aria-label="To Date"
                  value={toDate}
                  onChange={(e) => setToDate(e.target.value)}
                  className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm text-[var(--tf-text-primary)]"
                />
              </label>
            </>
          )}

          {(activeTab === 'DAILY_ATTENDANCE' || activeTab === 'MONTHLY_ATTENDANCE') && (
            <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
              Filter by Batch
              <select
                aria-label="Filter by Batch"
                value={selectedBatchId}
                onChange={(e) => setSelectedBatchId(e.target.value)}
                className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-2 text-sm text-[var(--tf-text-primary)]"
              >
                <option value="">All Accessible Batches</option>
                {batchOptions.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </label>
          )}

          {activeTab === 'STUDENT_INDIVIDUAL' && (
            <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
              Select Student
              <select
                aria-label="Select Student"
                value={selectedStudentId}
                onChange={(e) => setSelectedStudentId(e.target.value)}
                className="mt-1 block w-full rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-2 text-sm text-[var(--tf-text-primary)]"
              >
                <option value="">Choose a student…</option>
                {studentOptions.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.fullName} ({s.admissionNumber})
                  </option>
                ))}
              </select>
            </label>
          )}

          <div className="flex items-end">
            <button
              type="button"
              onClick={() => void loadActiveTabData()}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-2 text-xs font-semibold text-[var(--tf-navy-900)] hover:bg-[var(--tf-blue-50)]"
            >
              <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
              Refresh Report
            </button>
          </div>
        </div>
      </section>

      {statusMessage && (
        <div className="rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-800 flex items-center gap-2">
          <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{statusMessage}</span>
        </div>
      )}

      {errorMessage && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-medium text-rose-800">
          {errorMessage}
        </div>
      )}

      {loading && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-8 text-center text-sm text-[var(--tf-text-secondary)]">
          Loading point-in-time report metrics…
        </div>
      )}

      {/* DAILY ATTENDANCE TAB */}
      {!loading && activeTab === 'DAILY_ATTENDANCE' && dailyReport && (
        <div className="space-y-4">
          <div className="grid grid-cols-2 lg:grid-cols-5 gap-3">
            <MetricCard label="Scheduled Sessions" value={String(dailyReport.scheduledSessions)} sub={`${dailyReport.finalizedSessions} finalized • ${dailyReport.cancelledSessions} cancelled`} />
            <MetricCard label="Present / Eligible" value={`${dailyReport.totalPresent} / ${dailyReport.totalEligible}`} sub={`${dailyReport.overallAttendanceRate.toFixed(1)}% attendance`} />
            <MetricCard label="Absent / Late" value={`${dailyReport.totalAbsent} / ${dailyReport.totalLate}`} sub={`Leave: ${dailyReport.totalLeave}`} />
            <MetricCard label="WhatsApp Alerts" value={String(dailyReport.notificationSummary.totalAbsentAlerts)} sub={`Sent ${dailyReport.notificationSummary.sentCount} • Delivered ${dailyReport.notificationSummary.deliveredCount} • Read ${dailyReport.notificationSummary.readCount}`} />
            <MetricCard label="Delivery Exceptions" value={String(dailyReport.notificationSummary.failedCount)} sub={`Queued: ${dailyReport.notificationSummary.queuedCount} • Cancelled: ${dailyReport.notificationSummary.cancelledCount}`} />
          </div>

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
            <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white flex items-center justify-between">
              <h2 className="text-sm font-semibold">Daily Session & Batch Breakdown ({dailyReport.date})</h2>
              <span className="text-xs text-[var(--tf-blue-200)]">Scope: {dailyReport.scope}</span>
            </div>
            {dailyReport.sessions.length === 0 ? (
              <div className="p-6 text-sm text-[var(--tf-text-secondary)] text-center">
                No classes scheduled for {dailyReport.date} in your accessible scope.
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="min-w-full text-sm">
                  <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase tracking-wider">
                    <tr>
                      <th className="px-4 py-2.5">Batch</th>
                      <th className="px-4 py-2.5">Tutor</th>
                      <th className="px-4 py-2.5">Status</th>
                      <th className="px-4 py-2.5">Present / Eligible</th>
                      <th className="px-4 py-2.5">Absent</th>
                      <th className="px-4 py-2.5">Rate</th>
                      <th className="px-4 py-2.5">Absent Alerts</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                    {dailyReport.sessions.map((row) => (
                      <tr key={row.sessionId}>
                        <td className="px-4 py-2.5 font-medium text-[var(--tf-navy-900)]">{row.batchName}</td>
                        <td className="px-4 py-2.5 text-[var(--tf-text-secondary)]">{row.tutorName ?? 'Unassigned'}</td>
                        <td className="px-4 py-2.5">{row.sessionStatus}{row.finalized ? ' (Finalized)' : ''}</td>
                        <td className="px-4 py-2.5">{row.presentCount} / {row.eligibleCount}</td>
                        <td className="px-4 py-2.5">{row.absentCount}</td>
                        <td className="px-4 py-2.5 font-semibold">{row.attendanceRate.toFixed(1)}%</td>
                        <td className="px-4 py-2.5 text-xs text-[var(--tf-text-secondary)]">
                          Total {row.notifications.totalAbsentAlerts} • Failed {row.notifications.failedCount}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}

      {/* MONTHLY ATTENDANCE TAB */}
      {!loading && activeTab === 'MONTHLY_ATTENDANCE' && monthlyReport && (
        <div className="space-y-4">
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
            <MetricCard label="Billing Month" value={monthlyReport.billingMonth} sub={`${monthlyReport.fromDate} to ${monthlyReport.toDate}`} />
            <MetricCard label="Active Sessions" value={String(monthlyReport.totalActiveSessions)} sub={`${monthlyReport.cancelledSessions} cancelled excluded`} />
            <MetricCard label="Marked Records" value={String(monthlyReport.totalMarkedRecords)} sub={`Policies: Late=${monthlyReport.latePolicy}`} />
            <MetricCard label="Overall Attendance Rate" value={`${monthlyReport.overallAttendanceRate.toFixed(1)}%`} sub={`Scope: ${monthlyReport.scope}`} />
          </div>

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
            <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white">
              <h2 className="text-sm font-semibold">Batch & Student Attendance Comparison</h2>
            </div>
            {monthlyReport.batchComparison.length === 0 ? (
              <div className="p-6 text-sm text-[var(--tf-text-secondary)] text-center">
                No marked attendance sessions found for {monthlyReport.billingMonth}.
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="min-w-full text-sm">
                  <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase tracking-wider">
                    <tr>
                      <th className="px-4 py-2.5">Batch</th>
                      <th className="px-4 py-2.5">Sessions</th>
                      <th className="px-4 py-2.5">Present</th>
                      <th className="px-4 py-2.5">Absent</th>
                      <th className="px-4 py-2.5">Late / Leave</th>
                      <th className="px-4 py-2.5">Attendance Rate</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                    {monthlyReport.batchComparison.map((row) => (
                      <tr key={row.batchId}>
                        <td className="px-4 py-2.5 font-medium text-[var(--tf-navy-900)]">{row.batchName}</td>
                        <td className="px-4 py-2.5">{row.activeSessions}</td>
                        <td className="px-4 py-2.5">{row.presentCount}</td>
                        <td className="px-4 py-2.5">{row.absentCount}</td>
                        <td className="px-4 py-2.5">{row.lateCount} / {row.leaveCount}</td>
                        <td className="px-4 py-2.5 font-semibold">{row.attendanceRate.toFixed(1)}%</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}

      {/* FINANCE TAB (ADMIN ONLY) */}
      {!loading && activeTab === 'FINANCE' && financeReport && (
        <div className="space-y-4">
          <div className="flex items-center justify-between rounded-xl border border-[var(--tf-border-subtle)] bg-white px-4 py-3">
            <div className="text-sm font-semibold text-[var(--tf-navy-900)]">
              Fee & Ledger Reconciliation ({financeReport.fromDate} to {financeReport.toDate})
            </div>
            <span
              className={`rounded-full px-3 py-1 text-xs font-bold ${
                financeReport.reconciled
                  ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                  : 'bg-rose-50 text-rose-700 border border-rose-200'
              }`}
            >
              {financeReport.reconciled ? 'RECONCILED' : 'VARIANCE DETECTED'}
            </span>
          </div>

          <div className="grid grid-cols-2 lg:grid-cols-5 gap-3">
            <MetricCard label="Total Billed" value={formatMoney(financeReport.currencyCode, financeReport.totalBilled)} sub={`${financeReport.totalInvoices} active invoices`} />
            <MetricCard label="Net Collected" value={formatMoney(financeReport.currencyCode, financeReport.netCollected)} sub={`Gross ${formatMoney(financeReport.currencyCode, financeReport.totalCollectedGross)} - Refund ${formatMoney(financeReport.currencyCode, financeReport.totalRefunded)}`} />
            <MetricCard label="Waived & Discounts" value={formatMoney(financeReport.currencyCode, financeReport.totalWaived)} sub={`Discounts ${formatMoney(financeReport.currencyCode, financeReport.totalDiscounts)}`} />
            <MetricCard label="Outstanding Balance" value={formatMoney(financeReport.currencyCode, financeReport.totalOutstanding)} sub="Excludes void invoices" />
            <MetricCard label="Overdue Exposure" value={formatMoney(financeReport.currencyCode, financeReport.overdueAmount)} sub={`${financeReport.overdueInvoicesCount} overdue invoices`} />
          </div>

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
            <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white">
              <h2 className="text-sm font-semibold">Invoice Breakdown</h2>
            </div>
            {financeReport.invoices.length === 0 ? (
              <div className="p-6 text-sm text-[var(--tf-text-secondary)] text-center">
                No invoices issued in the selected period.
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="min-w-full text-sm">
                  <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase tracking-wider">
                    <tr>
                      <th className="px-4 py-2.5">Invoice #</th>
                      <th className="px-4 py-2.5">Student</th>
                      <th className="px-4 py-2.5">Month</th>
                      <th className="px-4 py-2.5">Status</th>
                      <th className="px-4 py-2.5">Billed</th>
                      <th className="px-4 py-2.5">Net Paid</th>
                      <th className="px-4 py-2.5">Balance</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                    {financeReport.invoices.map((inv) => (
                      <tr key={inv.invoiceId}>
                        <td className="px-4 py-2.5 font-medium text-[var(--tf-navy-900)]">{inv.invoiceNumber}</td>
                        <td className="px-4 py-2.5">{inv.studentName}</td>
                        <td className="px-4 py-2.5">{inv.billingMonth}</td>
                        <td className="px-4 py-2.5">{inv.status}</td>
                        <td className="px-4 py-2.5">{formatMoney(financeReport.currencyCode, inv.totalAmount)}</td>
                        <td className="px-4 py-2.5">{formatMoney(financeReport.currencyCode, inv.netCollectedAmount)}</td>
                        <td className="px-4 py-2.5 font-semibold">{formatMoney(financeReport.currencyCode, inv.balanceAmount)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}

      {/* CENTRE ADMIN TAB (ADMIN ONLY) */}
      {!loading && activeTab === 'CENTRE_ADMIN' && centreReport && (
        <div className="space-y-4">
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
            <MetricCard label="Active Students" value={String(centreReport.activeStudents)} sub={`Total ${centreReport.totalStudents} • Inactive ${centreReport.inactiveStudents} • Archived ${centreReport.archivedStudents}`} />
            <MetricCard label="New Admissions" value={String(centreReport.newAdmissionsInPeriod)} sub={`${centreReport.fromDate} to ${centreReport.toDate}`} />
            <MetricCard label="Active Batches" value={String(centreReport.activeBatches)} sub={`Inactive ${centreReport.inactiveBatches} • Unassigned ${centreReport.unassignedActiveBatches}`} />
            <MetricCard label="Active Tutors" value={String(centreReport.activeTutors)} sub="With session & attendance activity" />
          </div>

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
            <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white">
              <h2 className="text-sm font-semibold">Tutor Activity Summary</h2>
            </div>
            {centreReport.tutorActivity.length === 0 ? (
              <div className="p-6 text-sm text-[var(--tf-text-secondary)] text-center">
                No active tutor activity recorded yet.
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="min-w-full text-sm">
                  <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase tracking-wider">
                    <tr>
                      <th className="px-4 py-2.5">Tutor</th>
                      <th className="px-4 py-2.5">Assigned Batches</th>
                      <th className="px-4 py-2.5">Sessions (Completed / Total)</th>
                      <th className="px-4 py-2.5">Cancelled</th>
                      <th className="px-4 py-2.5">Attendance Marked</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                    {centreReport.tutorActivity.map((t) => (
                      <tr key={t.tutorId}>
                        <td className="px-4 py-2.5 font-medium text-[var(--tf-navy-900)]">{t.tutorName}</td>
                        <td className="px-4 py-2.5">{t.assignedBatchesCount}</td>
                        <td className="px-4 py-2.5">{t.completedSessionsInPeriod} / {t.totalSessionsInPeriod}</td>
                        <td className="px-4 py-2.5">{t.cancelledSessionsInPeriod}</td>
                        <td className="px-4 py-2.5 font-semibold">{t.attendanceRecordsMarked}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>
      )}

      {/* STUDENT INDIVIDUAL REPORT TAB */}
      {!loading && activeTab === 'STUDENT_INDIVIDUAL' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 space-y-4">
          {!studentReport ? (
            <div className="text-sm text-[var(--tf-text-secondary)] text-center">
              Select a student to view their consolidated attendance, billing, academics, and WhatsApp report.
            </div>
          ) : (
            <>
              <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2 border-b border-[var(--tf-border-subtle)] pb-4">
                <div>
                  <h2 className="text-lg font-bold text-[var(--tf-navy-900)]">
                    {studentReport.fullName} ({studentReport.admissionNumber})
                  </h2>
                  <p className="text-xs text-[var(--tf-text-secondary)]">
                    Grade: {studentReport.grade ?? 'N/A'} • Status: {studentReport.status} • Enrolled:{' '}
                    {studentReport.enrolledBatchNames.join(', ') || 'None'}
                  </p>
                </div>
                <span className="rounded-full bg-[var(--tf-blue-50)] px-3 py-1 text-xs font-semibold text-[var(--tf-navy-900)]">
                  WhatsApp Sent: {studentReport.whatsappNotificationsSent}
                </span>
              </div>

              <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
                <MetricCard label="Attendance Rate" value={`${studentReport.attendancePercentage.toFixed(1)}%`} sub={`P:${studentReport.attendancePresent} A:${studentReport.attendanceAbsent} L:${studentReport.attendanceLate}`} />
                <MetricCard label="Total Billed" value={formatMoney(studentReport.currencyCode, studentReport.totalBilled)} sub={`${studentReport.invoices.length} invoices`} />
                <MetricCard label="Total Paid" value={formatMoney(studentReport.currencyCode, studentReport.totalPaid)} sub={`Outstanding ${formatMoney(studentReport.currencyCode, studentReport.outstandingBalance)}`} />
                <MetricCard label="Academics Baseline" value={`${studentReport.recordedTestsCount} tests`} sub={`${studentReport.tutorRemarksCount} remarks (Sprint 9)`} />
              </div>
            </>
          )}
        </section>
      )}

      {/* SNAPSHOT JOBS TAB */}
      {!loading && activeTab === 'SNAPSHOT_JOBS' && (
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
          <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white flex items-center justify-between">
            <h2 className="text-sm font-semibold">Async Point-in-Time Snapshot Export Jobs</h2>
            <span className="text-xs text-[var(--tf-blue-200)]">Snapshots stay consistent even if records change after queueing</span>
          </div>
          {jobs.length === 0 ? (
            <div className="p-6 text-sm text-[var(--tf-text-secondary)] text-center">
              No snapshot export jobs queued yet. Use "Queue Snapshot Job" above to generate a frozen artifact.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="min-w-full text-sm">
                <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase tracking-wider">
                  <tr>
                    <th className="px-4 py-2.5">Report Type</th>
                    <th className="px-4 py-2.5">Format</th>
                    <th className="px-4 py-2.5">Scope</th>
                    <th className="px-4 py-2.5">Rows</th>
                    <th className="px-4 py-2.5">Status</th>
                    <th className="px-4 py-2.5">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                  {jobs.map((job) => (
                    <tr key={job.id}>
                      <td className="px-4 py-2.5 font-medium text-[var(--tf-navy-900)]">{job.reportType}</td>
                      <td className="px-4 py-2.5">{job.exportFormat}</td>
                      <td className="px-4 py-2.5">{job.scope}</td>
                      <td className="px-4 py-2.5">{job.rowCount}</td>
                      <td className="px-4 py-2.5">
                        <span className={`inline-flex rounded-full border px-2.5 py-0.5 text-xs font-semibold ${jobStatusBadge(job.status)}`}>
                          {job.status}
                        </span>
                      </td>
                      <td className="px-4 py-2.5">
                        {job.status === 'COMPLETED' ? (
                          <button
                            type="button"
                            onClick={() => void handleDownloadJobArtifact(job)}
                            className="inline-flex items-center gap-1 rounded-md bg-[var(--tf-blue-600)] px-2.5 py-1 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]"
                          >
                            <Download className="h-3.5 w-3.5" aria-hidden="true" />
                            Download
                          </button>
                        ) : (
                          <span className="text-xs text-[var(--tf-text-secondary)]">
                            {job.errorMessage ?? 'Pending'}
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {activeTab === 'MONTHLY_ACADEMIC' && (
        <MonthlyReportsPanel
          studentOptions={studentOptions}
          batchOptions={batchOptions}
        />
      )}
    </div>
  );
}

function MetricCard({ label, value, sub }: { label: string; value: string; sub: string }) {
  return (
    <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
      <div className="text-xs font-semibold uppercase tracking-wide text-[var(--tf-text-secondary)]">{label}</div>
      <div className="mt-1 text-xl font-bold text-[var(--tf-navy-900)]">{value}</div>
      <div className="mt-1 text-xs text-[var(--tf-text-secondary)]">{sub}</div>
    </div>
  );
}
