import { useEffect, useState } from 'react';
import {
  AlertTriangle,
  Bell,
  CheckCircle2,
  ClipboardCheck,
  Megaphone,
  Send,
  ShieldAlert,
  Sparkles,
  TrendingUp,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import {
  type AcademicAnalyticsDto,
  type AnnouncementCategory,
  type AnnouncementDto,
  type AnnouncementScope,
  type BatchOption,
  cancelTest,
  createAnnouncement,
  createManualRemark,
  createTest,
  dispatchDueAnnouncements,
  type EnrollmentOption,
  evaluateReminders,
  generateAiDraftRemark,
  getAcademicAnalytics,
  type GradingPolicy,
  listAcademicBatchOptions,
  listAcademicStudentOptions,
  listAnnouncements,
  listBatchActiveStudents,
  listRemarks,
  listScheduledReminders,
  listTestResults,
  listTestRevisions,
  listTests,
  notifyTestResults,
  recordTestResults,
  reviewRemark,
  type ScheduledReminderDto,
  sendRemarkToParent,
  type StudentOption,
  type TestAttendanceStatus,
  type TestDto,
  type TestResultDto,
  type TestResultRevisionDto,
  type TutorRemarkDto,
} from './academicsApi';

type AcademicTab = 'TESTS' | 'ANALYTICS_AI' | 'ANNOUNCEMENTS';

function todayIso(): string {
  return new Date().toISOString().slice(0, 10);
}

function approvalBadgeTone(status: TutorRemarkDto['approvalStatus']): string {
  switch (status) {
    case 'APPROVED':
      return 'bg-emerald-50 text-emerald-700 border-emerald-200';
    case 'REJECTED':
      return 'bg-rose-50 text-rose-700 border-rose-200';
    case 'PENDING_REVIEW':
      return 'bg-amber-50 text-amber-800 border-amber-200';
    default:
      return 'bg-slate-100 text-slate-700 border-slate-200';
  }
}

export function AcademicsWorkspaceView() {
  const { centre, hasPermission } = useAuth();
  const { mode } = useWorkspaceMode();

  const canApproveAi = hasPermission('ACADEMICS_APPROVE_AI');
  const canSendCentreWide =
    mode === 'admin' &&
    (hasPermission('CENTRE_MANAGE') || hasPermission('BATCH_VIEW_ALL') || hasPermission('REPORTS_VIEW_ALL'));

  const [activeTab, setActiveTab] = useState<AcademicTab>('TESTS');
  const [batches, setBatches] = useState<BatchOption[]>([]);
  const [students, setStudents] = useState<StudentOption[]>([]);
  const [selectedBatchId, setSelectedBatchId] = useState<string>('');
  const [selectedStudentId, setSelectedStudentId] = useState<string>('');

  const [tests, setTests] = useState<TestDto[]>([]);
  const [selectedTest, setSelectedTest] = useState<TestDto | null>(null);
  const [testResults, setTestResults] = useState<TestResultDto[]>([]);
  const [testRevisions, setTestRevisions] = useState<TestResultRevisionDto[]>([]);
  const [enrolledStudents, setEnrolledStudents] = useState<EnrollmentOption[]>([]);
  const [marksDraft, setMarksDraft] = useState<Record<string, string>>({});
  const [statusDraft, setStatusDraft] = useState<Record<string, TestAttendanceStatus>>({});
  const [revisionReason, setRevisionReason] = useState<string>('');
  const [notifyParentsOnResultSave, setNotifyParentsOnResultSave] = useState<boolean>(true);

  // Create test form
  const [testTitle, setTestTitle] = useState<string>('');
  const [testSubject, setTestSubject] = useState<string>('Mathematics');
  const [testDate, setTestDate] = useState<string>(todayIso);
  const [maxMarks, setMaxMarks] = useState<string>('50');
  const [passingMarks, setPassingMarks] = useState<string>('20');
  const [gradingPolicy, setGradingPolicy] = useState<GradingPolicy>('PERCENTAGE');

  // Analytics & Remarks / AI
  const [analytics, setAnalytics] = useState<AcademicAnalyticsDto | null>(null);
  const [remarks, setRemarks] = useState<TutorRemarkDto[]>([]);
  const [manualRemarkText, setManualRemarkText] = useState<string>('');
  const [aiRejectionReason, setAiRejectionReason] = useState<string>('');

  // Announcements & Reminders
  const [announcements, setAnnouncements] = useState<AnnouncementDto[]>([]);
  const [reminders, setReminders] = useState<ScheduledReminderDto[]>([]);
  const [annTitle, setAnnTitle] = useState<string>('');
  const [annBody, setAnnBody] = useState<string>('');
  const [annScope, setAnnScope] = useState<AnnouncementScope>(canSendCentreWide ? 'CENTRE_WIDE' : 'BATCH');
  const [annCategory, setAnnCategory] = useState<AnnouncementCategory>('GENERAL');
  const [annDispatchNow, setAnnDispatchNow] = useState<boolean>(true);
  const [annScheduledFor, setAnnScheduledFor] = useState<string>('');

  const [loading, setLoading] = useState<boolean>(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  useEffect(() => {
    setAnnScope(canSendCentreWide ? 'CENTRE_WIDE' : 'BATCH');
  }, [canSendCentreWide]);

  const loadWorkspaceBootstrap = async () => {
    setLoading(true);
    setErrorMessage(null);
    try {
      const [batchList, studentList, testList] = await Promise.all([
        listAcademicBatchOptions(),
        listAcademicStudentOptions(),
        listTests(selectedBatchId || undefined),
      ]);
      setBatches(batchList);
      setStudents(studentList);
      if (batchList.length > 0 && !selectedBatchId) {
        setSelectedBatchId(batchList[0].id);
      }
      if (studentList.length > 0 && !selectedStudentId) {
        setSelectedStudentId(studentList[0].id);
      }
      setTests(testList);
      if (testList.length > 0) {
        const keep = selectedTest ? testList.find((t) => t.id === selectedTest.id) : null;
        setSelectedTest(keep ?? testList[0]);
      } else {
        setSelectedTest(null);
      }
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to load academic workspace.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadWorkspaceBootstrap();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mode]);

  useEffect(() => {
    if (!selectedTest) {
      setTestResults([]);
      setTestRevisions([]);
      setEnrolledStudents([]);
      return;
    }
    let active = true;
    Promise.all([
      listTestResults(selectedTest.id),
      listTestRevisions(selectedTest.id),
      listBatchActiveStudents(selectedTest.batchId),
    ])
      .then(([res, rev, enrolled]) => {
        if (!active) return;
        setTestResults(res);
        setTestRevisions(rev);
        setEnrolledStudents(enrolled);
        const nextMarks: Record<string, string> = {};
        const nextStatus: Record<string, TestAttendanceStatus> = {};
        enrolled.forEach((stu) => {
          const existing = res.find((r) => r.studentId === stu.studentId);
          nextMarks[stu.studentId] =
            existing?.marksObtained != null ? String(existing.marksObtained) : '';
          nextStatus[stu.studentId] = existing?.attendanceStatus ?? 'APPEARED';
        });
        setMarksDraft(nextMarks);
        setStatusDraft(nextStatus);
      })
      .catch(() => {
        // Handled on explicit user actions
      });
    return () => {
      active = false;
    };
  }, [selectedTest]);

  useEffect(() => {
    if (activeTab === 'ANALYTICS_AI') {
      void Promise.all([
        getAcademicAnalytics(selectedBatchId || undefined),
        listRemarks(selectedStudentId || undefined),
      ])
        .then(([ana, rem]) => {
          setAnalytics(ana);
          setRemarks(rem);
        })
        .catch((err) =>
          setErrorMessage(err instanceof ApiError ? err.message : 'Unable to load analytics & remarks.')
        );
    } else if (activeTab === 'ANNOUNCEMENTS') {
      void Promise.all([listAnnouncements(), listScheduledReminders()])
        .then(([anns, rems]) => {
          setAnnouncements(anns);
          setReminders(rems);
        })
        .catch((err) =>
          setErrorMessage(err instanceof ApiError ? err.message : 'Unable to load announcements.')
        );
    }
  }, [activeTab, selectedBatchId, selectedStudentId]);

  const handleCreateTest = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedBatchId || !testTitle.trim()) return;
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const created = await createTest({
        batchId: selectedBatchId,
        subjectName: testSubject,
        title: testTitle,
        testDate,
        maxMarks: Number(maxMarks),
        passingMarks: Number(passingMarks),
        gradingPolicy,
        publishImmediately: false,
      });
      setTests((prev) => [created, ...prev]);
      setSelectedTest(created);
      setTestTitle('');
      setStatusMessage(`Created test "${created.title}" (${created.subjectName}).`);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to create test.');
    }
  };

  const handleSaveResults = async (publishTest: boolean) => {
    if (!selectedTest) return;
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const entries = enrolledStudents.map((stu) => {
        const st = statusDraft[stu.studentId] ?? 'APPEARED';
        const rawMark = marksDraft[stu.studentId];
        return {
          studentId: stu.studentId,
          attendanceStatus: st,
          marksObtained: st === 'APPEARED' && rawMark !== '' ? Number(rawMark) : null,
          revisionReason: revisionReason.trim() || undefined,
        };
      });
      const updatedResults = await recordTestResults(selectedTest.id, {
        publishTest,
        notifyParents: notifyParentsOnResultSave,
        entries,
      });
      setTestResults(updatedResults);
      const [refreshedTests, updatedRevs] = await Promise.all([
        listTests(selectedBatchId || undefined),
        listTestRevisions(selectedTest.id),
      ]);
      setTests(refreshedTests);
      const refreshedSelected = refreshedTests.find((t) => t.id === selectedTest.id);
      if (refreshedSelected) setSelectedTest(refreshedSelected);
      setTestRevisions(updatedRevs);
      setRevisionReason('');
      setStatusMessage(
        publishTest
          ? `Test scores saved & published${notifyParentsOnResultSave ? ' (WhatsApp results queued).' : '.'}`
          : 'Test scores updated.'
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Failed to save test results.');
    }
  };

  const handleNotifyResults = async () => {
    if (!selectedTest) return;
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const summary = await notifyTestResults(selectedTest.id);
      setStatusMessage(
        `Result alerts processed (${summary.eligibleCount} eligible): ${summary.sentCount} sent, ${summary.queuedCount} queued, ${summary.skippedOrFailedCount} skipped/failed.`
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to send test results to parents.');
    }
  };

  const handleCancelSelectedTest = async () => {
    if (!selectedTest) return;
    setErrorMessage(null);
    try {
      const updated = await cancelTest(selectedTest.id, 'Cancelled by instructor');
      setTests((prev) => prev.map((t) => (t.id === updated.id ? updated : t)));
      setSelectedTest(updated);
      setStatusMessage(`Test "${updated.title}" cancelled.`);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to cancel test.');
    }
  };

  const handleGenerateAiDraft = async () => {
    if (!selectedStudentId) return;
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const draft = await generateAiDraftRemark({
        studentId: selectedStudentId,
        batchId: selectedBatchId || undefined,
      });
      setRemarks((prev) => [draft, ...prev]);
      setStatusMessage(
        draft.aiInsufficientData
          ? 'Generated AI Draft with Insufficient-Data Warning (human review required).'
          : 'Generated AI Summary Draft (held for human approval before parent delivery).'
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to generate AI summary draft.');
    }
  };

  const handleCreateManualRemark = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedStudentId || !manualRemarkText.trim()) return;
    setErrorMessage(null);
    try {
      const created = await createManualRemark({
        studentId: selectedStudentId,
        batchId: selectedBatchId || undefined,
        remarkText: manualRemarkText,
        publishImmediately: true,
      });
      setRemarks((prev) => [created, ...prev]);
      setManualRemarkText('');
      setStatusMessage('Manual tutor remark saved and approved.');
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to save remark.');
    }
  };

  const handleReviewRemark = async (remarkId: string, approve: boolean) => {
    setErrorMessage(null);
    try {
      const updated = await reviewRemark(remarkId, {
        approve,
        rejectionReason: !approve ? aiRejectionReason || 'Needs manual correction' : undefined,
      });
      setRemarks((prev) => prev.map((r) => (r.id === updated.id ? updated : r)));
      setAiRejectionReason('');
      setStatusMessage(approve ? 'Remark approved for parent visibility.' : 'AI draft rejected.');
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Review action failed.');
    }
  };

  const handleSendRemarkToParent = async (remarkId: string) => {
    setErrorMessage(null);
    try {
      const updated = await sendRemarkToParent(remarkId);
      setRemarks((prev) => prev.map((r) => (r.id === updated.id ? updated : r)));
      setStatusMessage(`Approved remark sent to parent via WhatsApp.`);
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to deliver remark externally.');
    }
  };

  const handleSendAnnouncement = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!annTitle.trim() || !annBody.trim()) return;
    setErrorMessage(null);
    try {
      const created = await createAnnouncement({
        title: annTitle,
        messageBody: annBody,
        audienceScope: annScope,
        batchId: annScope === 'BATCH' ? selectedBatchId : undefined,
        category: annCategory,
        scheduledFor: !annDispatchNow && annScheduledFor ? new Date(annScheduledFor).toISOString() : undefined,
        dispatchNow: annDispatchNow,
      });
      setAnnouncements((prev) => [created, ...prev]);
      setAnnTitle('');
      setAnnBody('');
      setAnnScheduledFor('');
      setStatusMessage(
        annDispatchNow
          ? `Announcement dispatched: ${created.sentCount} sent, ${created.skippedInactiveCount} inactive skipped, ${created.skippedOptOutCount} opted-out skipped.`
          : `Announcement scheduled (${created.totalTargeted} targeted) for ${created.scheduledFor}.`
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Announcement dispatch failed.');
    }
  };

  const handleDispatchDueAnnouncements = async () => {
    setErrorMessage(null);
    try {
      const summary = await dispatchDueAnnouncements();
      setAnnouncements(await listAnnouncements());
      setStatusMessage(
        `Due announcements processed: ${summary.announcementsDispatched} dispatched, ${summary.sentCount} sent, ${summary.queuedCount} queued, ${summary.skippedCount} skipped.`
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Unable to dispatch scheduled announcements.');
    }
  };

  const handleEvaluateReminders = async () => {
    setErrorMessage(null);
    try {
      const result = await evaluateReminders();
      setReminders(await listScheduledReminders());
      setStatusMessage(
        `Evaluated reminders: ${result.testsReminded} tests, ${result.pendingAttendanceReminded} pending attendance, ${result.upcomingClassesReminded} upcoming classes, ${result.unresolvedFeesReminded} unpaid fees.`
      );
    } catch (err) {
      setErrorMessage(err instanceof ApiError ? err.message : 'Reminder evaluation failed.');
    }
  };

  return (
    <div className="space-y-6">
      <section className="rounded-2xl bg-[var(--tf-navy-900)] text-white p-6 shadow-sm">
        <div className="flex flex-col lg:flex-row lg:items-center lg:justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full bg-white/10 px-3 py-1 text-xs font-medium text-[var(--tf-blue-100)]">
              <span>{mode === 'admin' ? 'Admin Academics, Announcements & AI Review' : 'Tutor Tests, Remarks & Batch Notices'}</span>
              <span>•</span>
              <span>{centre?.name}</span>
            </div>
            <h1 className="mt-2 text-2xl font-bold tracking-tight">Academics, Announcements & Bounded AI</h1>
            <p className="mt-1 text-sm text-[var(--tf-blue-200)]">
              Track tests with revision audits, dispatch consent-aware announcements, and review data-grounded AI drafts before parent delivery.
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <select
              aria-label="Workspace Batch Filter"
              value={selectedBatchId}
              onChange={(e) => setSelectedBatchId(e.target.value)}
              className="rounded-lg bg-white/10 border border-white/20 px-3 py-2 text-xs font-semibold text-white"
            >
              {batches.map((b) => (
                <option key={b.id} value={b.id} className="text-slate-900">
                  {b.name} ({b.grade})
                </option>
              ))}
            </select>
          </div>
        </div>
      </section>

      <nav className="flex flex-wrap gap-2 rounded-xl border border-[var(--tf-border-subtle)] bg-white p-3" role="tablist">
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'TESTS'}
          onClick={() => setActiveTab('TESTS')}
          className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-semibold ${
            activeTab === 'TESTS'
              ? 'bg-[var(--tf-mode-primary)] text-white'
              : 'bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)]'
          }`}
        >
          <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
          Tests & Marks
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'ANALYTICS_AI'}
          onClick={() => setActiveTab('ANALYTICS_AI')}
          className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-semibold ${
            activeTab === 'ANALYTICS_AI'
              ? 'bg-[var(--tf-mode-primary)] text-white'
              : 'bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)]'
          }`}
        >
          <Sparkles className="h-4 w-4" aria-hidden="true" />
          Progress & AI Review
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'ANNOUNCEMENTS'}
          onClick={() => setActiveTab('ANNOUNCEMENTS')}
          className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-semibold ${
            activeTab === 'ANNOUNCEMENTS'
              ? 'bg-[var(--tf-mode-primary)] text-white'
              : 'bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)]'
          }`}
        >
          <Megaphone className="h-4 w-4" aria-hidden="true" />
          Announcements & Reminders
        </button>
      </nav>

      {statusMessage && (
        <div className="rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-800 flex items-center gap-2">
          <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{statusMessage}</span>
        </div>
      )}

      {errorMessage && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-medium text-rose-800 flex items-center gap-2">
          <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{errorMessage}</span>
        </div>
      )}

      {loading && (
        <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 text-center text-sm text-[var(--tf-text-secondary)]">
          Loading academics workspace…
        </div>
      )}

      {/* TAB 1: TESTS & MARKS */}
      {!loading && activeTab === 'TESTS' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <section className="lg:col-span-5 space-y-4">
            <form
              onSubmit={(e) => void handleCreateTest(e)}
              className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 space-y-3"
            >
              <h2 className="text-sm font-bold text-[var(--tf-navy-900)]">Schedule New Assessment</h2>
              <input
                type="text"
                aria-label="Test Title"
                required
                placeholder="e.g., Term 1 Algebra Quiz"
                value={testTitle}
                onChange={(e) => setTestTitle(e.target.value)}
                className="w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  type="text"
                  aria-label="Subject Name"
                  required
                  value={testSubject}
                  onChange={(e) => setTestSubject(e.target.value)}
                  className="rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
                />
                <input
                  type="date"
                  aria-label="Test Date"
                  required
                  value={testDate}
                  onChange={(e) => setTestDate(e.target.value)}
                  className="rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
                />
              </div>
              <div className="grid grid-cols-3 gap-2">
                <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                  Max Marks
                  <input
                    type="number"
                    aria-label="Max Marks"
                    min="1"
                    value={maxMarks}
                    onChange={(e) => setMaxMarks(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-subtle)] px-2.5 py-1.5 text-sm"
                  />
                </label>
                <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                  Passing
                  <input
                    type="number"
                    aria-label="Passing Marks"
                    min="0"
                    value={passingMarks}
                    onChange={(e) => setPassingMarks(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-subtle)] px-2.5 py-1.5 text-sm"
                  />
                </label>
                <label className="text-xs font-semibold text-[var(--tf-text-secondary)]">
                  Policy
                  <select
                    aria-label="Grading Policy"
                    value={gradingPolicy}
                    onChange={(e) => setGradingPolicy(e.target.value as GradingPolicy)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-subtle)] bg-white px-2 py-1.5 text-sm"
                  >
                    <option value="PERCENTAGE">PERCENTAGE</option>
                    <option value="PASS_FAIL">PASS_FAIL</option>
                    <option value="GRADE_BANDS">GRADE_BANDS</option>
                  </select>
                </label>
              </div>
              <button
                type="submit"
                className="w-full rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]"
              >
                Create Test
              </button>
            </form>

            <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
              <div className="px-4 py-2.5 bg-[var(--tf-navy-900)] text-white text-xs font-semibold">
                Assessments ({tests.length})
              </div>
              {tests.length === 0 ? (
                <div className="p-4 text-xs text-center text-[var(--tf-text-secondary)]">
                  No assessments scheduled yet.
                </div>
              ) : (
                <ul className="divide-y divide-[var(--tf-border-subtle)]">
                  {tests.map((t) => (
                    <li key={t.id}>
                      <button
                        type="button"
                        onClick={() => setSelectedTest(t)}
                        className={`w-full text-left px-4 py-3 hover:bg-[var(--tf-blue-50)] ${
                          selectedTest?.id === t.id ? 'bg-[var(--tf-blue-50)]' : ''
                        }`}
                      >
                        <div className="flex items-center justify-between">
                          <span className="text-sm font-semibold text-[var(--tf-navy-900)]">{t.title}</span>
                          <span className="rounded-full border border-[var(--tf-border-subtle)] px-2 py-0.5 text-[11px] font-semibold">
                            {t.status}
                          </span>
                        </div>
                        <div className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                          {t.subjectName} • {t.testDate} • Max {t.maxMarks} • Avg {t.classAveragePercentage.toFixed(1)}%
                        </div>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </section>

          <section className="lg:col-span-7 space-y-4">
            {!selectedTest ? (
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-8 text-center text-sm text-[var(--tf-text-secondary)]">
                Select or create a test to record marks and view revision history.
              </div>
            ) : (
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--tf-border-subtle)] pb-3">
                  <div>
                    <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                      {selectedTest.title} ({selectedTest.subjectName})
                    </h2>
                    <p className="text-xs text-[var(--tf-text-secondary)]">
                      Max {selectedTest.maxMarks} • Passing {selectedTest.passingMarks} • Status: {selectedTest.status}
                    </p>
                  </div>
                  {selectedTest.status !== 'CANCELLED' && (
                    <button
                      type="button"
                      onClick={() => void handleCancelSelectedTest()}
                      className="rounded-lg border border-rose-200 px-3 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-50"
                    >
                      Cancel Test
                    </button>
                  )}
                </div>

                {enrolledStudents.length === 0 ? (
                  <div className="text-xs text-[var(--tf-text-secondary)]">
                    No active students enrolled in this batch. ({testResults.length} stored results)
                  </div>
                ) : (
                  <div className="space-y-3">
                    <table className="min-w-full text-sm">
                      <thead className="bg-[var(--tf-blue-50)] text-[var(--tf-navy-900)] text-left text-xs uppercase">
                        <tr>
                          <th className="px-3 py-2">Student</th>
                          <th className="px-3 py-2">Status</th>
                          <th className="px-3 py-2">Marks (/ {selectedTest.maxMarks})</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                        {enrolledStudents.map((stu) => (
                          <tr key={stu.studentId}>
                            <td className="px-3 py-2 font-medium">{stu.studentName}</td>
                            <td className="px-3 py-2">
                              <select
                                aria-label={`Status ${stu.studentName}`}
                                value={statusDraft[stu.studentId] ?? 'APPEARED'}
                                onChange={(e) =>
                                  setStatusDraft((prev) => ({
                                    ...prev,
                                    [stu.studentId]: e.target.value as TestAttendanceStatus,
                                  }))
                                }
                                className="rounded border border-[var(--tf-border-subtle)] px-2 py-1 text-xs"
                              >
                                <option value="APPEARED">APPEARED</option>
                                <option value="ABSENT">ABSENT</option>
                                <option value="EXEMPT">EXEMPT</option>
                              </select>
                            </td>
                            <td className="px-3 py-2">
                              <input
                                type="number"
                                aria-label={`Marks ${stu.studentName}`}
                                disabled={(statusDraft[stu.studentId] ?? 'APPEARED') !== 'APPEARED'}
                                value={marksDraft[stu.studentId] ?? ''}
                                onChange={(e) =>
                                  setMarksDraft((prev) => ({ ...prev, [stu.studentId]: e.target.value }))
                                }
                                className="w-24 rounded border border-[var(--tf-border-subtle)] px-2 py-1 text-xs"
                              />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>

                    {selectedTest.status === 'PUBLISHED' && (
                      <input
                        type="text"
                        aria-label="Revision Reason"
                        placeholder="Mandatory reason when revising published marks…"
                        value={revisionReason}
                        onChange={(e) => setRevisionReason(e.target.value)}
                        className="w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-xs"
                      />
                    )}

                    {selectedTest.status !== 'CANCELLED' && (
                      <div className="space-y-2.5">
                        <label className="flex items-center gap-2 text-xs font-medium text-[var(--tf-text-primary)]">
                          <input
                            type="checkbox"
                            checked={notifyParentsOnResultSave}
                            onChange={(e) => setNotifyParentsOnResultSave(e.target.checked)}
                          />
                          Notify eligible parents via WhatsApp when publishing or revising results
                        </label>
                        <div className="flex flex-wrap gap-2">
                          <button
                            type="button"
                            onClick={() => void handleSaveResults(false)}
                            className="rounded-lg border border-[var(--tf-border-subtle)] px-3.5 py-2 text-xs font-semibold text-[var(--tf-navy-900)]"
                          >
                            Save Scores
                          </button>
                          {selectedTest.status === 'DRAFT' && (
                            <button
                              type="button"
                              onClick={() => void handleSaveResults(true)}
                              className="rounded-lg bg-[var(--tf-blue-600)] px-3.5 py-2 text-xs font-semibold text-white"
                            >
                              Save & Publish Test
                            </button>
                          )}
                          {selectedTest.status === 'PUBLISHED' && (
                            <button
                              type="button"
                              onClick={() => void handleNotifyResults()}
                              className="rounded-lg bg-[var(--tf-navy-800)] px-3.5 py-2 text-xs font-semibold text-white"
                            >
                              Send Results to Parents
                            </button>
                          )}
                        </div>
                      </div>
                    )}
                  </div>
                )}

                {testRevisions.length > 0 && (
                  <div className="pt-3 border-t border-[var(--tf-border-subtle)]">
                    <h3 className="text-xs font-bold uppercase tracking-wide text-[var(--tf-text-secondary)]">
                      Post-Publish Revision Audit ({testRevisions.length})
                    </h3>
                    <ul className="mt-2 space-y-1.5 text-xs">
                      {testRevisions.map((rev) => (
                        <li key={rev.id} className="rounded bg-[var(--tf-blue-50)] px-3 py-2">
                          <span className="font-semibold">{rev.studentName}:</span>{' '}
                          {rev.previousMarks ?? 'AB'} → {rev.newMarks ?? 'AB'} — <em>{rev.revisionReason}</em>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </div>
            )}
          </section>
        </div>
      )}

      {/* TAB 2: PROGRESS ANALYTICS & BOUNDED AI REVIEW */}
      {!loading && activeTab === 'ANALYTICS_AI' && (
        <div className="space-y-6">
          {analytics && (
            <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
                <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Published Tests</div>
                <div className="mt-1 text-xl font-bold text-[var(--tf-navy-900)]">{analytics.publishedTestsCount}</div>
              </div>
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
                <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Overall Average</div>
                <div className="mt-1 text-xl font-bold text-[var(--tf-navy-900)]">
                  {analytics.overallAveragePercentage.toFixed(1)}%
                </div>
              </div>
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
                <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Pass Rate</div>
                <div className="mt-1 text-xl font-bold text-[var(--tf-navy-900)]">
                  {analytics.passRatePercentage.toFixed(1)}%
                </div>
              </div>
              <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4">
                <div className="text-xs font-semibold text-[var(--tf-text-secondary)]">Graded Entries</div>
                <div className="mt-1 text-xl font-bold text-[var(--tf-navy-900)]">{analytics.totalAppearedEntries}</div>
              </div>
            </div>
          )}

          {analytics && analytics.studentProgress.length > 0 && (
            <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-hidden">
              <div className="px-4 py-3 bg-[var(--tf-navy-900)] text-white flex items-center gap-2">
                <TrendingUp className="h-4 w-4" aria-hidden="true" />
                <h2 className="text-sm font-semibold">Student Academic Progress Comparison</h2>
              </div>
              <div className="overflow-x-auto">
                <table className="min-w-full text-sm">
                  <thead className="bg-[var(--tf-blue-50)] text-left text-xs uppercase text-[var(--tf-navy-900)]">
                    <tr>
                      <th className="px-4 py-2.5">Student</th>
                      <th className="px-4 py-2.5">Tests Appeared</th>
                      <th className="px-4 py-2.5">Average Score</th>
                      <th className="px-4 py-2.5">Attendance %</th>
                      <th className="px-4 py-2.5">Trend</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                    {analytics.studentProgress.map((sp) => (
                      <tr key={sp.studentId}>
                        <td className="px-4 py-2.5 font-medium">{sp.fullName}</td>
                        <td className="px-4 py-2.5">{sp.testsAppeared}</td>
                        <td className="px-4 py-2.5 font-semibold">{sp.averagePercentage.toFixed(1)}%</td>
                        <td className="px-4 py-2.5">{sp.attendancePercentage.toFixed(1)}%</td>
                        <td className="px-4 py-2.5 text-xs font-semibold">{sp.trendLabel}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                  Tutor Remarks & Constrained AI Summary Drafts
                </h2>
                <p className="text-xs text-[var(--tf-text-secondary)]">
                  AI drafts are grounded strictly in stored test & attendance records and remain blocked from parent delivery until approved by a human reviewer.
                </p>
              </div>
              <div className="flex items-center gap-2">
                <select
                  aria-label="Remark Target Student"
                  value={selectedStudentId}
                  onChange={(e) => setSelectedStudentId(e.target.value)}
                  className="rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-1.5 text-xs font-semibold"
                >
                  {students.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.fullName} ({s.admissionNumber})
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={() => void handleGenerateAiDraft()}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-amber-600 hover:bg-amber-700 px-3 py-1.5 text-xs font-semibold text-white"
                >
                  <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                  Generate AI Draft
                </button>
              </div>
            </div>

            <form onSubmit={(e) => void handleCreateManualRemark(e)} className="flex gap-2">
              <input
                type="text"
                aria-label="Manual Tutor Remark"
                placeholder="Write direct tutor observation for parent summary…"
                value={manualRemarkText}
                onChange={(e) => setManualRemarkText(e.target.value)}
                className="flex-1 rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
              />
              <button
                type="submit"
                className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white"
              >
                Save Remark
              </button>
            </form>

            <div className="space-y-3">
              {remarks.map((r) => (
                <div
                  key={r.id}
                  className="rounded-xl border border-[var(--tf-border-subtle)] p-4 space-y-2 bg-[var(--tf-bg-canvas)]"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-bold text-[var(--tf-navy-900)]">{r.studentName}</span>
                      {r.aiGenerated && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-amber-100 border border-amber-300 px-2.5 py-0.5 text-xs font-bold text-amber-900">
                          <ShieldAlert className="h-3 w-3" aria-hidden="true" />
                          {r.uiDisclosureBadge}
                        </span>
                      )}
                      {r.aiInsufficientData && (
                        <span className="rounded-full bg-rose-100 px-2.5 py-0.5 text-xs font-semibold text-rose-800">
                          Insufficient Data Warning ({r.aiDataPointsCount} records)
                        </span>
                      )}
                    </div>
                    <span className={`rounded-full border px-2.5 py-0.5 text-xs font-semibold ${approvalBadgeTone(r.approvalStatus)}`}>
                      {r.approvalStatus}
                    </span>
                  </div>
                  <p className="text-sm text-[var(--tf-text-primary)]">{r.remarkText}</p>
                  <div className="flex flex-wrap items-center gap-2 pt-1">
                    {r.approvalStatus === 'PENDING_REVIEW' && canApproveAi && (
                      <>
                        <button
                          type="button"
                          onClick={() => void handleReviewRemark(r.id, true)}
                          className="rounded-lg bg-emerald-600 px-3 py-1 text-xs font-semibold text-white"
                        >
                          Approve AI Summary
                        </button>
                        <input
                          type="text"
                          aria-label="Rejection Reason"
                          placeholder="Rejection reason"
                          value={aiRejectionReason}
                          onChange={(e) => setAiRejectionReason(e.target.value)}
                          className="rounded border border-[var(--tf-border-subtle)] bg-white px-2 py-1 text-xs"
                        />
                        <button
                          type="button"
                          onClick={() => void handleReviewRemark(r.id, false)}
                          className="rounded-lg border border-rose-300 px-3 py-1 text-xs font-semibold text-rose-700"
                        >
                          Reject
                        </button>
                      </>
                    )}
                    <button
                      type="button"
                      disabled={r.approvalStatus !== 'APPROVED'}
                      onClick={() => void handleSendRemarkToParent(r.id)}
                      className="inline-flex items-center gap-1 rounded-lg bg-[var(--tf-navy-900)] px-3 py-1 text-xs font-semibold text-white disabled:opacity-40"
                    >
                      <Send className="h-3 w-3" aria-hidden="true" />
                      {r.deliveredAt ? 'Delivered to Parent' : 'Send to Parent'}
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </section>
        </div>
      )}

      {/* TAB 3: ANNOUNCEMENTS & MULTI-CATEGORY REMINDERS */}
      {!loading && activeTab === 'ANNOUNCEMENTS' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <section className="lg:col-span-6 space-y-4">
            <form
              onSubmit={(e) => void handleSendAnnouncement(e)}
              className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3"
            >
              <h2 className="text-base font-bold text-[var(--tf-navy-900)]">Compose Announcement</h2>
              <div className="grid grid-cols-2 gap-2">
                <select
                  aria-label="Audience Scope"
                  value={annScope}
                  onChange={(e) => setAnnScope(e.target.value as AnnouncementScope)}
                  className="rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-2 text-xs font-semibold"
                >
                  {canSendCentreWide && <option value="CENTRE_WIDE">CENTRE_WIDE</option>}
                  <option value="BATCH">BATCH (Assigned Batch)</option>
                </select>
                <select
                  aria-label="Announcement Category"
                  value={annCategory}
                  onChange={(e) => setAnnCategory(e.target.value as AnnouncementCategory)}
                  className="rounded-lg border border-[var(--tf-border-subtle)] bg-white px-3 py-2 text-xs font-semibold"
                >
                  <option value="GENERAL">GENERAL</option>
                  <option value="TEST_ALERT">TEST_ALERT</option>
                  <option value="CLASS_REMINDER">CLASS_REMINDER</option>
                  <option value="FEE_REMINDER">FEE_REMINDER</option>
                </select>
              </div>
              <input
                type="text"
                aria-label="Announcement Title"
                required
                placeholder="Announcement headline"
                value={annTitle}
                onChange={(e) => setAnnTitle(e.target.value)}
                className="w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
              />
              <textarea
                aria-label="Announcement Message"
                required
                rows={3}
                placeholder="Parent-safe message content…"
                value={annBody}
                onChange={(e) => setAnnBody(e.target.value)}
                className="w-full rounded-lg border border-[var(--tf-border-subtle)] px-3 py-2 text-sm"
              />
              <div className="space-y-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3 text-xs">
                <label className="flex items-center gap-2 font-medium text-[var(--tf-text-primary)]">
                  <input
                    type="checkbox"
                    checked={annDispatchNow}
                    onChange={(e) => setAnnDispatchNow(e.target.checked)}
                  />
                  Send immediately (uncheck to schedule for a future date/time)
                </label>
                {!annDispatchNow && (
                  <div>
                    <label htmlFor="ann-scheduled-for" className="block text-[11px] font-semibold text-[var(--tf-text-secondary)]">
                      Schedule Dispatch Time
                    </label>
                    <input
                      id="ann-scheduled-for"
                      type="datetime-local"
                      required
                      value={annScheduledFor}
                      onChange={(e) => setAnnScheduledFor(e.target.value)}
                      className="mt-1 w-full rounded border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
                    />
                  </div>
                )}
              </div>
              <button
                type="submit"
                className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white"
              >
                <Send className="h-3.5 w-3.5" aria-hidden="true" />
                {annDispatchNow ? 'Dispatch Announcement' : 'Schedule Announcement'}
              </button>
            </form>

            <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <h3 className="text-xs font-bold uppercase text-[var(--tf-text-secondary)]">
                  Recent Announcements ({announcements.length})
                </h3>
                <button
                  type="button"
                  onClick={() => void handleDispatchDueAnnouncements()}
                  className="rounded border border-[var(--tf-blue-600)] bg-white px-2.5 py-1 text-[11px] font-semibold text-[var(--tf-blue-700)] hover:bg-[#EFF6FF]"
                >
                  Dispatch Due Now
                </button>
              </div>
              {announcements.map((a) => (
                <div key={a.id} className="rounded-lg border border-[var(--tf-border-subtle)] p-3 text-xs space-y-1">
                  <div className="flex flex-wrap justify-between gap-2 font-bold text-[var(--tf-navy-900)]">
                    <span>{a.title}</span>
                    <span className="font-mono text-[11px]">
                      {a.audienceScope} • {a.status}
                    </span>
                  </div>
                  <p className="text-[var(--tf-text-secondary)]">{a.messageBody}</p>
                  <div className="text-[11px] font-semibold text-[var(--tf-navy-800)]">
                    Sent: {a.sentCount} • Skipped Inactive: {a.skippedInactiveCount} • Skipped Opt-Out: {a.skippedOptOutCount}
                  </div>
                  <div className="font-mono text-[10px] text-[var(--tf-text-muted)]">
                    Scheduled: {a.scheduledFor}
                  </div>
                </div>
              ))}
            </div>
          </section>

          <section className="lg:col-span-6 rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Bell className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
                <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                  Multi-Category Scheduled Reminders
                </h2>
              </div>
              <button
                type="button"
                onClick={() => void handleEvaluateReminders()}
                className="rounded-lg bg-[var(--tf-navy-900)] px-3.5 py-2 text-xs font-semibold text-white"
              >
                Evaluate & Send Reminders
              </button>
            </div>
            <p className="text-xs text-[var(--tf-text-secondary)]">
              Idempotently checks upcoming tests, pending attendance finalizations, upcoming classes, and unpaid fee invoices.
            </p>
            <ul className="space-y-2 text-xs">
              {reminders.length === 0 ? (
                <li className="text-[var(--tf-text-secondary)]">No scheduled reminders logged yet.</li>
              ) : (
                reminders.map((rem) => (
                  <li key={rem.id} className="rounded-lg bg-[var(--tf-blue-50)] p-3 flex justify-between gap-2">
                    <div>
                      <span className="font-bold text-[var(--tf-navy-900)]">[{rem.reminderKind}]</span>{' '}
                      {rem.messageSummary}
                      <div className="text-[10px] text-[var(--tf-text-muted)] mt-0.5">
                        Channel: {rem.channel} • Dispatched: {rem.dispatchedCount}
                      </div>
                    </div>
                    <span className="font-semibold shrink-0">{rem.status}</span>
                  </li>
                ))
              )}
            </ul>
          </section>
        </div>
      )}
    </div>
  );
}
