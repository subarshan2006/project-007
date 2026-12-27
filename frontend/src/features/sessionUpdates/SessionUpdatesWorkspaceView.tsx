import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  MessageSquareText,
  Mic,
  Pause,
  Play,
  RotateCcw,
  Search,
  Send,
  Sparkles,
  Square,
  Users,
} from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { ApiError } from '../../shared/api/apiClient';
import { enqueueOfflineOperation, isOfflineNetworkError } from '../../shared/offline/offlineQueue';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  DailyStudyVerificationEditor,
  type StudentOption,
  type StructuredEditableStudentRow,
} from './DailyStudyVerificationEditor';
import { ScannerWorkspacePanel } from './ScannerWorkspacePanel';
import {
  type DailyStudyActivity,
  type DailyStudyInputMethod,
  type ParentMessagePreviewDto,
  type SessionStudentRosterItem,
  type SessionUpdateDto,
  type SessionUpdateMode,
  type TamilPreviewDto,
  type TodaySessionSummary,
  dispatchDailyStudyDraft,
  fetchRecentSessionUpdates,
  fetchSessionUpdateContext,
  parseDailyStudyMessage,
  previewDailyStudyParentMessages,
  previewSessionUpdateTamil,
  sendBatchSessionUpdate,
  sendStudentSessionUpdates,
  transcribeDailyStudyAudio,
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

const SAMPLE_MESSAGE =
  'Subarshan completed 20 sums in Algebra and 10 sums in Trigonometry.\nSuperson completed 15 sums in Algebra.';

type WorkspaceTab = 'message' | 'voice' | 'image' | 'batch' | 'history';

type BrowserSpeechRec = {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  onresult: ((ev: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((ev: { error?: string }) => void) | null;
  start: () => void;
  stop: () => void;
};

function makeKey() {
  return `${Date.now()}-${Math.random().toString(16).slice(2, 8)}`;
}

function summarizeActivitiesForApi(activities: DailyStudyActivity[]) {
  const valid = activities.filter((a) => a.subject.trim() || a.topic.trim() || a.quantity != null);
  const topics = Array.from(
    new Set(valid.map((a) => [a.subject.trim(), a.topic.trim()].filter(Boolean).join(' - ')))
  ).join(', ');
  const covered = valid
    .map((a) => {
      const base = a.topic.trim() || 'Classwork';
      const qtyPart =
        a.quantity != null ? `: ${a.quantity}${a.unit ? ` ${a.unit}` : ''}` : '';
      const corrPart = a.correctAnswers != null ? ` (${a.correctAnswers} correct)` : '';
      return `${base}${qtyPart}${corrPart}`;
    })
    .join('; ');
  return {
    topics: topics || 'Daily Study',
    sessionCovered: covered || 'Completed class study',
  };
}

export function SessionUpdatesWorkspaceView() {
  const [tab, setTab] = useState<WorkspaceTab>('message');
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [allStudents, setAllStudents] = useState<StudentDto[]>([]);
  const [todaySessions, setTodaySessions] = useState<TodaySessionSummary[]>([]);
  const [roster, setRoster] = useState<SessionStudentRosterItem[]>([]);
  const [recentUpdates, setRecentUpdates] = useState<SessionUpdateDto[]>([]);

  const [selectedDate, setSelectedDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [selectedBatchId, setSelectedBatchId] = useState('');
  const [selectedSessionId, setSelectedSessionId] = useState('');
  const [defaultSubject, setDefaultSubject] = useState('');
  const [studentSearch, setStudentSearch] = useState('');

  // Message-Based Entry State
  const [messageInput, setMessageInput] = useState('');
  const [messageRows, setMessageRows] = useState<StructuredEditableStudentRow[]>([]);
  const [messageExtractionNote, setMessageExtractionNote] = useState<string | null>(null);

  // Voice-Based Entry State
  const [voiceLang, setVoiceLang] = useState<'en-IN' | 'ta-IN'>('en-IN');
  const [recordingState, setRecordingState] = useState<'idle' | 'recording' | 'paused' | 'stopped'>('idle');
  const [recordingSeconds, setRecordingSeconds] = useState(0);
  const [recordedBlob, setRecordedBlob] = useState<Blob | null>(null);
  const [voiceTranscript, setVoiceTranscript] = useState('');
  const [voiceRows, setVoiceRows] = useState<StructuredEditableStudentRow[]>([]);
  const [voiceNote, setVoiceNote] = useState<string | null>(null);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const speechRecRef = useRef<BrowserSpeechRec | null>(null);
  const audioChunksRef = useRef<Blob[]>([]);
  const timerRef = useRef<number | null>(null);

  // Image Scanner State
  const [extractedRows, setExtractedRows] = useState<StructuredEditableStudentRow[]>([]);

  // Batch-Wise Quick Form
  const [batchTopics, setBatchTopics] = useState('');
  const [batchCovered, setBatchCovered] = useState('');
  const [batchHomework, setBatchHomework] = useState('');
  const [batchTamilPreview, setBatchTamilPreview] = useState<TamilPreviewDto | null>(null);
  const [selectedBatchStudentIds, setSelectedBatchStudentIds] = useState<string[]>([]);
  const [onlyPresentStudents, setOnlyPresentStudents] = useState(true);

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
        text: err instanceof Error ? err.message : 'Failed to load Daily Study workspace.',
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
        text: err instanceof Error ? err.message : 'Unable to load batch roster.',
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
      if (timerRef.current) window.clearInterval(timerRef.current);
      speechRecRef.current?.stop();
    };
  }, []);

  const studentOptions: StudentOption[] = useMemo(() => {
    if (roster.length > 0) {
      return roster.map((r) => ({
        id: r.studentId,
        name: r.fullName,
        admissionNumber: r.admissionNumber,
        preferredLanguage: r.parentLanguage || 'en',
      }));
    }
    return allStudents.map((s) => {
      const primary = s.guardians.find((g) => g.primaryContact) ?? s.guardians[0];
      return {
        id: s.id,
        name: s.fullName,
        admissionNumber: s.admissionNumber,
        preferredLanguage: primary?.preferredLanguage ?? 'en',
      };
    });
  }, [roster, allStudents]);

  const getStudentLanguage = (studentId: string): string => {
    const opt = studentOptions.find((o) => o.id === studentId);
    return opt?.preferredLanguage ?? 'en';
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

  // Stats for top KPI strip
  const activeReviewRows = tab === 'message' ? messageRows : tab === 'voice' ? voiceRows : extractedRows;
  const pendingVerificationCount = activeReviewRows.filter((r) => !r.studentId).length;
  const draftUpdatesCount = recentUpdates.filter((u) => u.status === 'DRAFT').length;
  const loggedTodayCount = recentUpdates
    .filter((u) => u.updateDate === selectedDate)
    .reduce((acc, u) => acc + u.entries.length, 0);

  const convertParsedRecordsToEditable = (
    records: Awaited<ReturnType<typeof parseDailyStudyMessage>>['records'],
    inputMethod: DailyStudyInputMethod
  ): StructuredEditableStudentRow[] =>
    records.map((rec) => ({
      rowKey: makeKey(),
      studentId: rec.matchedStudentId ?? '',
      extractedStudentName: rec.extractedStudentName,
      matchStatus: rec.matchStatus,
      ambiguousCandidates: rec.ambiguousCandidates,
      confidenceScore: rec.confidence,
      warnings: rec.warnings,
      activities: rec.activities.length > 0 ? rec.activities : [],
      homework: rec.homework ?? '',
      remarks: rec.remarks ?? '',
      inputMethod,
    }));

  const handleExtractMessage = async () => {
    if (!messageInput.trim()) {
      setBanner({ tone: 'absent', text: 'Type or paste a study progress message first.' });
      return;
    }
    setWorking(true);
    setBanner(null);
    setMessageExtractionNote(null);
    try {
      const res = await parseDailyStudyMessage({
        messageText: messageInput,
        batchId: selectedBatchId || undefined,
        updateDate: selectedDate,
        defaultSubject: defaultSubject.trim() || undefined,
      });
      setMessageRows(convertParsedRecordsToEditable(res.records, 'MESSAGE'));
      setMessageExtractionNote(
        res.warning ||
          `Extracted ${res.records.length} student record(s) via ${res.extractionMode}. Review details and confirm before sending.`
      );
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Could not extract structured study records.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleSaveOrSendStructured = async (
    rows: StructuredEditableStudentRow[],
    mode: SessionUpdateMode,
    saveAsDraft: boolean,
    resetAfter: () => void
  ) => {
    const valid = rows.filter(
      (r) => r.studentId && r.activities.some((a) => a.subject.trim() || a.topic.trim() || a.quantity != null)
    );
    if (valid.length === 0) {
      setBanner({ tone: 'absent', text: 'Select a valid student and at least one study activity.' });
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
        saveAsDraft,
        entries: valid.map((r) => {
          const summary = summarizeActivitiesForApi(r.activities);
          return {
            studentId: r.studentId,
            extractedStudentName: r.extractedStudentName,
            topics: summary.topics,
            sessionCovered: summary.sessionCovered,
            homework: r.homework.trim() || undefined,
            confidenceScore: r.confidenceScore ?? undefined,
            activities: r.activities,
            verificationStatus: saveAsDraft ? 'DRAFT' : 'VERIFIED',
            inputMethod: r.inputMethod,
            remarks: r.remarks.trim() || undefined,
          };
        }),
      });
      setBanner({
        tone: 'present',
        text: saveAsDraft
          ? `Saved ${created.entries.length} Daily Study draft(s). Review under History & Drafts when ready to send.`
          : `Sent ${created.sentCount} individualized Daily Study update(s) (${created.failedCount} failed) in each parent's preferred language.`,
      });
      resetAfter();
      setRecentUpdates(await fetchRecentSessionUpdates());
    } catch (err) {
      if (isOfflineNetworkError(err)) {
        const offlinePayload = {
          batchId: selectedBatchId || undefined,
          classSessionId: selectedSessionId || undefined,
          updateDate: selectedDate,
          mode,
          saveAsDraft: true,
          entries: valid.map((r) => {
            const summary = summarizeActivitiesForApi(r.activities);
            return {
              studentId: r.studentId,
              extractedStudentName: r.extractedStudentName,
              topics: summary.topics,
              sessionCovered: summary.sessionCovered,
              homework: r.homework.trim() || undefined,
              confidenceScore: r.confidenceScore ?? undefined,
              activities: r.activities,
              verificationStatus: 'DRAFT',
              inputMethod: r.inputMethod,
              remarks: r.remarks.trim() || undefined,
            };
          }),
        };
        await enqueueOfflineOperation({
          dedupKey: `daily-study:${selectedBatchId || 'all'}:${selectedDate}:${mode}`,
          operationType: 'DAILY_STUDY_DRAFT',
          label: `Daily Study draft (${valid.length} student(s) • ${selectedDate})`,
          endpoint: '/api/v1/session-updates/students',
          method: 'POST',
          payload: offlinePayload,
        });
        setBanner({
          tone: 'present',
          text: `Offline mode: queued ${valid.length} Daily Study draft(s) locally. WhatsApp dispatch waits until back online.`,
        });
        resetAfter();
      } else {
        setBanner({
          tone: 'absent',
          text: err instanceof ApiError ? err.message : 'Failed to save Daily Study records.',
        });
      }
    } finally {
      setWorking(false);
    }
  };

  const handlePreviewParentMessages = async (
    rows: StructuredEditableStudentRow[]
  ): Promise<ParentMessagePreviewDto[]> => {
    return previewDailyStudyParentMessages({
      updateDate: selectedDate,
      entries: rows
        .filter((r) => r.studentId)
        .map((r) => {
          const opt = studentOptions.find((o) => o.id === r.studentId);
          const summary = summarizeActivitiesForApi(r.activities);
          return {
            studentId: r.studentId,
            studentName: opt?.name,
            preferredLanguage: opt?.preferredLanguage,
            activities: r.activities,
            topics: summary.topics,
            sessionCovered: summary.sessionCovered,
            homework: r.homework.trim() || undefined,
            remarks: r.remarks.trim() || undefined,
          };
        }),
    });
  };

  // Voice recording handlers
  const startTimer = () => {
    if (timerRef.current) window.clearInterval(timerRef.current);
    timerRef.current = window.setInterval(() => {
      setRecordingSeconds((s) => s + 1);
    }, 1000);
  };

  const stopTimer = () => {
    if (timerRef.current) {
      window.clearInterval(timerRef.current);
      timerRef.current = null;
    }
  };

  const handleStartVoice = async () => {
    setVoiceNote(null);
    setBanner(null);
    audioChunksRef.current = [];
    setRecordedBlob(null);
    setRecordingSeconds(0);

    // Try browser live SpeechRecognition if available
    const SpeechRecCtor =
      (window as unknown as { SpeechRecognition?: new () => BrowserSpeechRec; webkitSpeechRecognition?: new () => BrowserSpeechRec })
        .SpeechRecognition ??
      (window as unknown as { webkitSpeechRecognition?: new () => BrowserSpeechRec }).webkitSpeechRecognition;

    if (SpeechRecCtor) {
      try {
        const rec = new SpeechRecCtor();
        rec.continuous = true;
        rec.interimResults = true;
        rec.lang = voiceLang;
        rec.onresult = (ev) => {
          let collected = '';
          for (let i = 0; i < ev.results.length; i += 1) {
            collected += ev.results[i][0].transcript + ' ';
          }
          setVoiceTranscript(collected.trim());
        };
        rec.onerror = () => {
          // Graceful silence; user can also record audio or type
        };
        rec.start();
        speechRecRef.current = rec;
      } catch {
        // Fallback smoothly
      }
    }

    if (navigator.mediaDevices && typeof MediaRecorder !== 'undefined') {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
        const recorder = new MediaRecorder(stream);
        recorder.ondataavailable = (ev) => {
          if (ev.data.size > 0) audioChunksRef.current.push(ev.data);
        };
        recorder.onstop = () => {
          stream.getTracks().forEach((t) => t.stop());
          if (audioChunksRef.current.length > 0) {
            setRecordedBlob(new Blob(audioChunksRef.current, { type: recorder.mimeType || 'audio/webm' }));
          }
        };
        recorder.start();
        mediaRecorderRef.current = recorder;
        setRecordingState('recording');
        startTimer();
        return;
      } catch {
        setVoiceNote(
          'Microphone audio capture unavailable or blocked. Type or dictate directly in the transcript editor below.'
        );
      }
    }

    setRecordingState('recording');
    startTimer();
  };

  const handlePauseVoice = () => {
    mediaRecorderRef.current?.pause();
    speechRecRef.current?.stop();
    stopTimer();
    setRecordingState('paused');
  };

  const handleResumeVoice = () => {
    mediaRecorderRef.current?.resume();
    try {
      speechRecRef.current?.start();
    } catch {
      // Ignore if speech engine requires fresh start
    }
    startTimer();
    setRecordingState('recording');
  };

  const handleStopVoice = () => {
    mediaRecorderRef.current?.stop();
    speechRecRef.current?.stop();
    stopTimer();
    setRecordingState('stopped');
  };

  const handleRetryVoice = () => {
    mediaRecorderRef.current?.stop();
    speechRecRef.current?.stop();
    stopTimer();
    setRecordingState('idle');
    setRecordingSeconds(0);
    setRecordedBlob(null);
    setVoiceTranscript('');
    setVoiceRows([]);
    setVoiceNote(null);
  };

  const handleTranscribeClip = async () => {
    if (!recordedBlob) return;
    setWorking(true);
    setVoiceNote(null);
    try {
      const res = await transcribeDailyStudyAudio(recordedBlob, voiceLang);
      if (res.transcript) {
        setVoiceTranscript(res.transcript);
      }
      if (res.warning) {
        setVoiceNote(res.warning);
      }
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Audio transcription failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleExtractFromVoiceTranscript = async () => {
    if (!voiceTranscript.trim()) {
      setBanner({ tone: 'absent', text: 'Record audio or type a voice transcript first.' });
      return;
    }
    setWorking(true);
    setBanner(null);
    try {
      const res = await parseDailyStudyMessage({
        messageText: voiceTranscript,
        batchId: selectedBatchId || undefined,
        updateDate: selectedDate,
        defaultSubject: defaultSubject.trim() || undefined,
      });
      setVoiceRows(convertParsedRecordsToEditable(res.records, 'VOICE'));
      setVoiceNote(
        `Extracted ${res.records.length} student record(s) from voice transcript. Verify matches before sending.`
      );
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to parse voice transcript.',
      });
    } finally {
      setWorking(false);
    }
  };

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
        text: `Batch update dispatched: ${created.sentCount} sent, ${created.failedCount} failed.`,
      });
      setRecentUpdates(await fetchRecentSessionUpdates());
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to dispatch batch update.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleDispatchDraft = async (updateId: string) => {
    setWorking(true);
    setBanner(null);
    try {
      const dispatched = await dispatchDailyStudyDraft(updateId);
      setBanner({
        tone: 'present',
        text: `Dispatched draft: ${dispatched.sentCount} sent, ${dispatched.failedCount} failed.`,
      });
      setRecentUpdates(await fetchRecentSessionUpdates());
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to dispatch draft.',
      });
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="space-y-5">
      {/* Header & Top Selectors */}
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-text-primary)]">
            Daily Study Workspace
          </h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Capture student learning progress via natural-language messages, handwritten scans, or voice — then preview and notify parents in Tamil, English, or Tanglish.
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
            <option value="">All Authorised Students</option>
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name} ({b.grade})
              </option>
            ))}
          </select>
          <input
            type="text"
            aria-label="Default subject filter"
            value={defaultSubject}
            onChange={(e) => setDefaultSubject(e.target.value)}
            placeholder="Subject hint (opt)…"
            className="w-36 rounded-lg border border-[var(--tf-border-input)] bg-white px-2.5 py-1.5 text-xs"
          />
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
                  if (found.subject && !defaultSubject) setDefaultSubject(found.subject);
                }
              }}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs"
            >
              <option value="">Today&apos;s Scheduled Class…</option>
              {todaySessions.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.batchName} {s.subject ? `— ${s.subject}` : ''}
                </option>
              ))}
            </select>
          )}
        </div>
      </div>

      {/* Live Daily Study Stats Strip */}
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <div className="rounded-xl border border-slate-200 bg-white p-3.5">
          <div className="text-[11px] font-medium text-slate-500">Authorised Students</div>
          <div className="mt-1 text-xl font-bold text-slate-900">{studentOptions.length}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-3.5">
          <div className="text-[11px] font-medium text-slate-500">Logged on {selectedDate}</div>
          <div className="mt-1 text-xl font-bold text-indigo-600">{loggedTodayCount}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-3.5">
          <div className="text-[11px] font-medium text-slate-500">Saved Drafts</div>
          <div className="mt-1 text-xl font-bold text-amber-600">{draftUpdatesCount}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-3.5">
          <div className="text-[11px] font-medium text-slate-500">Pending Verification</div>
          <div className="mt-1 text-xl font-bold text-slate-900">{pendingVerificationCount}</div>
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

      {/* Workspace Tabs + Quick Student Search */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--tf-border-subtle)] pb-2.5">
        <div className="flex flex-wrap gap-2">
          {(
            [
              { id: 'message', label: 'Message Entry', icon: MessageSquareText },
              { id: 'voice', label: 'Voice Entry', icon: Mic },
              { id: 'image', label: 'Scanner Entry', icon: Camera },
              { id: 'batch', label: 'Batch Quick', icon: Users },
              { id: 'history', label: `History & Drafts (${recentUpdates.length})`, icon: Send },
            ] as const
          ).map((item) => {
            const Icon = item.icon;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setTab(item.id)}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-2 text-xs font-semibold transition ${
                  tab === item.id
                    ? 'bg-[var(--tf-mode-primary)] text-white shadow-sm'
                    : 'bg-white text-[var(--tf-text-secondary)] border border-[var(--tf-border-input)] hover:bg-[var(--tf-bg-subtle)]'
                }`}
              >
                <Icon className="h-3.5 w-3.5" aria-hidden="true" />
                {item.label}
              </button>
            );
          })}
        </div>

        <div className="relative">
          <Search className="h-3.5 w-3.5 text-slate-400 absolute left-2.5 top-2.5" aria-hidden="true" />
          <input
            type="search"
            aria-label="Filter study records by student"
            value={studentSearch}
            onChange={(e) => setStudentSearch(e.target.value)}
            placeholder="Filter extracted students…"
            className="w-52 rounded-lg border border-[var(--tf-border-input)] bg-white pl-8 pr-3 py-1.5 text-xs"
          />
        </div>
      </div>

      {/* METHOD 1: Message-Based Daily Study Entry */}
      {tab === 'message' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h2 className="text-base font-semibold text-slate-900">
                  Natural-Language Message Composer
                </h2>
                <p className="text-xs text-slate-500">
                  Enter one or multiple students, subjects, and quantities in English, Tamil, or Tanglish. Missing metrics are never invented.
                </p>
              </div>
              <button
                type="button"
                onClick={() => setMessageInput(SAMPLE_MESSAGE)}
                className="text-xs font-semibold text-indigo-600 hover:underline"
              >
                Insert multi-student example
              </button>
            </div>

            <textarea
              aria-label="Daily study message input"
              rows={4}
              value={messageInput}
              onChange={(e) => setMessageInput(e.target.value)}
              placeholder={
                'Example:\nSubarshan completed 20 sums in Algebra and 10 sums in Trigonometry.\nSuperson completed 15 sums in Algebra.\nPriya completed English grammar exercises 1 to 10.'
              }
              className="w-full rounded-xl border border-slate-300 bg-slate-50/50 p-3.5 text-sm focus:bg-white focus:border-indigo-500 focus:outline-none"
            />

            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-1.5 text-[11px] text-slate-500">
                <span>Supports:</span>
                <code className="rounded bg-slate-100 px-1.5 py-0.5">Name completed X sums in Topic</code>
                <code className="rounded bg-slate-100 px-1.5 py-0.5">Name - Maths - Algebra - 20 sums</code>
                <code className="rounded bg-slate-100 px-1.5 py-0.5">Tamil &amp; Tanglish</code>
              </div>
              <Button
                variant="primary"
                size="sm"
                loading={working}
                disabled={!messageInput.trim()}
                leftIcon={<Sparkles className="h-3.5 w-3.5" />}
                onClick={() => void handleExtractMessage()}
              >
                Extract Study Records
              </Button>
            </div>

            {messageExtractionNote && (
              <div className="rounded-lg border border-indigo-200 bg-indigo-50 px-3.5 py-2 text-xs text-indigo-900">
                {messageExtractionNote}
              </div>
            )}
          </div>

          <DailyStudyVerificationEditor
            rows={messageRows}
            onChangeRows={setMessageRows}
            studentOptions={studentOptions}
            studentSearch={studentSearch}
            working={working}
            emptyLabel="Type a study message above and click Extract Study Records, or start a manual entry."
            onSaveDraft={(rows) =>
              void handleSaveOrSendStructured(rows, 'MESSAGE_NLP', true, () => {
                setMessageRows([]);
                setMessageInput('');
                setMessageExtractionNote(null);
              })
            }
            onConfirmAndSend={(rows) =>
              void handleSaveOrSendStructured(rows, 'MESSAGE_NLP', false, () => {
                setMessageRows([]);
                setMessageInput('');
                setMessageExtractionNote(null);
              })
            }
            onPreviewMessages={handlePreviewParentMessages}
          />
        </div>
      )}

      {/* METHOD 3: Voice-Based Daily Study Entry */}
      {tab === 'voice' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-semibold text-slate-900">
                  Voice Study Note Recorder
                </h2>
                <p className="text-xs text-slate-500">
                  Speak naturally in English, Tamil, or Tanglish, review or edit the transcript, then extract structured records.
                </p>
              </div>
              <select
                aria-label="Speech recognition language"
                value={voiceLang}
                onChange={(e) => setVoiceLang(e.target.value as 'en-IN' | 'ta-IN')}
                className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
              >
                <option value="en-IN">English / Tanglish (India)</option>
                <option value="ta-IN">Tamil (தமிழ் - India)</option>
              </select>
            </div>

            <div className="flex flex-wrap items-center gap-2 rounded-xl border border-slate-200 bg-slate-50 p-3.5">
              {recordingState === 'idle' || recordingState === 'stopped' ? (
                <Button
                  variant="primary"
                  size="sm"
                  leftIcon={<Mic className="h-3.5 w-3.5" />}
                  onClick={() => void handleStartVoice()}
                >
                  {recordingState === 'stopped' ? 'Record New Clip' : 'Start Recording'}
                </Button>
              ) : null}

              {recordingState === 'recording' && (
                <Button
                  variant="secondary"
                  size="sm"
                  leftIcon={<Pause className="h-3.5 w-3.5" />}
                  onClick={handlePauseVoice}
                >
                  Pause
                </Button>
              )}

              {recordingState === 'paused' && (
                <Button
                  variant="secondary"
                  size="sm"
                  leftIcon={<Play className="h-3.5 w-3.5" />}
                  onClick={handleResumeVoice}
                >
                  Resume
                </Button>
              )}

              {(recordingState === 'recording' || recordingState === 'paused') && (
                <Button
                  variant="danger"
                  size="sm"
                  leftIcon={<Square className="h-3.5 w-3.5" />}
                  onClick={handleStopVoice}
                >
                  Stop
                </Button>
              )}

              <Button
                variant="secondary"
                size="sm"
                leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
                onClick={handleRetryVoice}
              >
                Retry
              </Button>

              <span className="ml-auto font-mono text-xs text-slate-600">
                {recordingState === 'recording' ? '● Recording ' : ''}
                {String(Math.floor(recordingSeconds / 60)).padStart(2, '0')}:
                {String(recordingSeconds % 60).padStart(2, '0')}
              </span>
            </div>

            {recordedBlob && (
              <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-indigo-200 bg-indigo-50 px-3 py-2 text-xs">
                <span className="text-indigo-900">
                  Audio clip captured ({Math.round(recordedBlob.size / 1024)} KB).
                </span>
                <Button
                  variant="secondary"
                  size="sm"
                  loading={working}
                  onClick={() => void handleTranscribeClip()}
                >
                  Transcribe Audio Clip
                </Button>
              </div>
            )}

            <div>
              <label htmlFor="voice-transcript-box" className="block text-xs font-semibold text-slate-700 mb-1">
                Editable Speech Transcript
              </label>
              <textarea
                id="voice-transcript-box"
                rows={3}
                value={voiceTranscript}
                onChange={(e) => setVoiceTranscript(e.target.value)}
                placeholder="Today Subarshan completed 20 Algebra problems and Superson completed 10 Trigonometry problems."
                className="w-full rounded-xl border border-slate-300 bg-white p-3 text-sm"
              />
            </div>

            <div className="flex justify-end">
              <Button
                variant="primary"
                size="sm"
                loading={working}
                disabled={!voiceTranscript.trim()}
                leftIcon={<Sparkles className="h-3.5 w-3.5" />}
                onClick={() => void handleExtractFromVoiceTranscript()}
              >
                Extract Structured Study Data
              </Button>
            </div>

            {voiceNote && (
              <div className="rounded-lg border border-indigo-200 bg-indigo-50 px-3.5 py-2 text-xs text-indigo-900">
                {voiceNote}
              </div>
            )}
          </div>

          <DailyStudyVerificationEditor
            rows={voiceRows}
            onChangeRows={setVoiceRows}
            studentOptions={studentOptions}
            studentSearch={studentSearch}
            working={working}
            emptyLabel="Record a voice note or edit the transcript above, then extract structured records."
            onSaveDraft={(rows) =>
              void handleSaveOrSendStructured(rows, 'VOICE', true, () => {
                setVoiceRows([]);
                setVoiceTranscript('');
                setVoiceNote(null);
              })
            }
            onConfirmAndSend={(rows) =>
              void handleSaveOrSendStructured(rows, 'VOICE', false, () => {
                setVoiceRows([]);
                setVoiceTranscript('');
                setVoiceNote(null);
              })
            }
            onPreviewMessages={handlePreviewParentMessages}
          />
        </div>
      )}

      {/* METHOD 2: Multi-Page Scanner-Based Daily Study Entry */}
      {tab === 'image' && (
        <ScannerWorkspacePanel
          selectedBatchId={selectedBatchId}
          selectedDate={selectedDate}
          studentOptions={studentOptions}
          studentSearch={studentSearch}
          working={working}
          setWorking={setWorking}
          extractedRows={extractedRows}
          setExtractedRows={setExtractedRows}
          onBanner={setBanner}
          onSaveDraft={(rows) =>
            void handleSaveOrSendStructured(rows, 'IMAGE_SHEET', true, () => {
              setExtractedRows([]);
            })
          }
          onConfirmAndSend={(rows) =>
            void handleSaveOrSendStructured(rows, 'IMAGE_SHEET', false, () => {
              setExtractedRows([]);
            })
          }
          onPreviewMessages={handlePreviewParentMessages}
        />
      )}

      {/* Batch Quick Update */}
      {tab === 'batch' && (
        <form
          onSubmit={handleBatchSubmit}
          className="rounded-xl border border-slate-200 bg-white p-5 space-y-4"
        >
          <div className="space-y-2">
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              <span className="font-semibold text-slate-600">Quick Topics:</span>
              {TOPIC_CHIPS.map((chip) => (
                <button
                  key={chip}
                  type="button"
                  onClick={() => setBatchTopics((prev) => (prev.trim() ? `${prev}, ${chip}` : chip))}
                  className="rounded-full border border-slate-200 bg-slate-50 px-2.5 py-0.5 text-[11px] font-medium hover:bg-indigo-50"
                >
                  + {chip}
                </button>
              ))}
            </div>
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              <span className="font-semibold text-slate-600">Quick Actions:</span>
              {ACTION_CHIPS.map((chip) => (
                <button
                  key={chip}
                  type="button"
                  onClick={() => setBatchCovered((prev) => (prev.trim() ? `${prev}. ${chip}` : chip))}
                  className="rounded-full border border-slate-200 bg-white px-2.5 py-0.5 text-[11px] font-medium hover:bg-indigo-50"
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
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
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
                className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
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
              className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </div>

          {hasTamilInBatchSelection && (
            <div className="rounded-lg border border-indigo-200 bg-indigo-50 p-3.5 space-y-1.5">
              <div className="flex items-center justify-between text-xs font-semibold text-slate-900">
                <span>Automatic Tamil Translation Preview</span>
                <StatusBadge tone="finalized">Auto Tamil</StatusBadge>
              </div>
              <p className="text-xs text-slate-700">
                {batchTamilPreview?.sampleMessage ||
                  'Type English topics above — Tamil parents will receive a Tamil translation.'}
              </p>
            </div>
          )}

          <div className="border-t border-slate-200 pt-4 space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-slate-800">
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
              <p className="text-xs text-slate-500">
                {loading ? 'Loading batch students…' : 'Select a batch with enrolled students above.'}
              </p>
            ) : (
              <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
                {roster.map((stu) => {
                  const checked = selectedBatchStudentIds.includes(stu.studentId);
                  return (
                    <label
                      key={stu.studentId}
                      className="flex items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs cursor-pointer"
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
                          <StatusBadge tone={stu.attendanceStatus === 'ABSENT' ? 'absent' : 'present'}>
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
            <Button
              type="submit"
              variant="primary"
              size="sm"
              loading={working}
              disabled={selectedBatchStudentIds.length === 0}
              leftIcon={<Send className="h-3.5 w-3.5" />}
            >
              Send Batch Update to Parents
            </Button>
          </div>
        </form>
      )}

      {/* History & Saved Drafts */}
      {tab === 'history' && (
        <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
          <h2 className="text-base font-semibold text-slate-900">
            Daily Study History &amp; Saved Drafts
          </h2>
          {recentUpdates.length === 0 ? (
            <p className="text-sm text-slate-500">No daily study records yet.</p>
          ) : (
            <div className="space-y-3">
              {recentUpdates.map((u) => (
                <div
                  key={u.id}
                  className="rounded-lg border border-slate-200 bg-slate-50/70 p-4 space-y-2.5"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <StatusBadge tone="finalized">{u.mode}</StatusBadge>
                      <span className="font-semibold text-sm text-slate-900">
                        {u.batchName || 'Individual Students'}
                      </span>
                      <span className="font-mono text-xs text-slate-500">{u.updateDate}</span>
                    </div>
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      {u.status === 'DRAFT' ? (
                        <>
                          <StatusBadge tone="late">DRAFT</StatusBadge>
                          <Button
                            variant="primary"
                            size="sm"
                            loading={working}
                            leftIcon={<Send className="h-3 w-3" />}
                            onClick={() => void handleDispatchDraft(u.id)}
                          >
                            Confirm &amp; Send Draft
                          </Button>
                        </>
                      ) : (
                        <>
                          <StatusBadge tone="present">{u.sentCount} Sent</StatusBadge>
                          {u.failedCount > 0 && (
                            <StatusBadge tone="absent">{u.failedCount} Failed</StatusBadge>
                          )}
                        </>
                      )}
                    </div>
                  </div>
                  <div className="space-y-1.5 border-t border-slate-200 pt-2 text-xs">
                    {u.entries.map((entry) => (
                      <div key={entry.id} className="flex flex-wrap items-center justify-between gap-2">
                        <div>
                          <strong>{entry.studentName}</strong> — {entry.topics}:{' '}
                          <span className="text-slate-600">{entry.sessionCovered}</span>
                          {entry.remarks && (
                            <span className="ml-2 italic text-slate-500">({entry.remarks})</span>
                          )}
                        </div>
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
