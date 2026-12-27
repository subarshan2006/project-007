import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  Camera,
  Crop,
  Download,
  FileText,
  RotateCw,
  Trash2,
  Upload,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  DailyStudyVerificationEditor,
  type StudentOption,
  type StructuredEditableStudentRow,
} from './DailyStudyVerificationEditor';
import {
  type ParentMessagePreviewDto,
  downloadDailyStudyRegisterTemplate,
  extractSessionSheetPages,
} from './sessionUpdatesApi';

interface QueuedScanPage {
  id: string;
  file: File;
  previewUrl: string | null;
  isPdf: boolean;
  rotation: number;
  cropMarginPct: 0 | 8 | 16;
  qualityNote: string | null;
}

interface ScannerWorkspacePanelProps {
  selectedBatchId: string;
  selectedDate: string;
  studentOptions: StudentOption[];
  studentSearch: string;
  working: boolean;
  setWorking: (v: boolean) => void;
  extractedRows: StructuredEditableStudentRow[];
  setExtractedRows: React.Dispatch<React.SetStateAction<StructuredEditableStudentRow[]>>;
  onBanner: (b: { tone: 'present' | 'absent'; text: string } | null) => void;
  onSaveDraft: (rows: StructuredEditableStudentRow[]) => void;
  onConfirmAndSend: (rows: StructuredEditableStudentRow[]) => void;
  onPreviewMessages: (rows: StructuredEditableStudentRow[]) => Promise<ParentMessagePreviewDto[]>;
}

async function inspectImageQuality(file: File): Promise<string | null> {
  if (file.type === 'application/pdf' || typeof Image === 'undefined') return null;
  if (typeof navigator !== 'undefined' && /jsdom/i.test(navigator.userAgent)) return null;
  return new Promise((resolve) => {
    let settled = false;
    const url = URL.createObjectURL(file);
    const finish = (note: string | null) => {
      if (settled) return;
      settled = true;
      URL.revokeObjectURL(url);
      resolve(note);
    };
    const timer = window.setTimeout(() => finish(null), 500);
    const img = new Image();
    img.onload = () => {
      window.clearTimeout(timer);
      try {
        if (img.naturalWidth < 500 || img.naturalHeight < 500) {
          finish(`Low resolution (${img.naturalWidth}×${img.naturalHeight}px). Move closer for clearer text.`);
          return;
        }
        const canvas = document.createElement('canvas');
        canvas.width = 64;
        canvas.height = 64;
        const ctx = canvas.getContext('2d');
        if (ctx) {
          ctx.drawImage(img, 0, 0, 64, 64);
          const data = ctx.getImageData(0, 0, 64, 64).data;
          let sum = 0;
          for (let i = 0; i < data.length; i += 4) {
            sum += 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
          }
          const avgBrightness = sum / (data.length / 4);
          if (avgBrightness < 55) {
            finish('Image looks dark. Retake in better lighting if handwriting extraction misses text.');
            return;
          }
        }
        finish(null);
      } catch {
        finish(null);
      }
    };
    img.onerror = () => {
      window.clearTimeout(timer);
      finish(null);
    };
    img.src = url;
  });
}

async function renderTransformedImageBlob(page: QueuedScanPage): Promise<{ blob: Blob; fileName: string }> {
  if (page.isPdf || (page.rotation === 0 && page.cropMarginPct === 0) || !page.previewUrl) {
    return { blob: page.file, fileName: page.file.name };
  }
  if (typeof navigator !== 'undefined' && /jsdom/i.test(navigator.userAgent)) {
    return { blob: page.file, fileName: page.file.name };
  }
  return new Promise((resolve) => {
    let settled = false;
    const finish = (res: { blob: Blob; fileName: string }) => {
      if (settled) return;
      settled = true;
      resolve(res);
    };
    const timer = window.setTimeout(() => finish({ blob: page.file, fileName: page.file.name }), 500);
    const img = new Image();
    img.onload = () => {
      window.clearTimeout(timer);
      try {
        const margin = page.cropMarginPct / 100;
        const sx = Math.round(img.naturalWidth * margin);
        const sy = Math.round(img.naturalHeight * margin);
        const sw = Math.max(10, Math.round(img.naturalWidth * (1 - 2 * margin)));
        const sh = Math.max(10, Math.round(img.naturalHeight * (1 - 2 * margin)));

        const rotated = page.rotation % 180 !== 0;
        const canvas = document.createElement('canvas');
        canvas.width = rotated ? sh : sw;
        canvas.height = rotated ? sw : sh;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          finish({ blob: page.file, fileName: page.file.name });
          return;
        }
        ctx.translate(canvas.width / 2, canvas.height / 2);
        ctx.rotate((page.rotation * Math.PI) / 180);
        ctx.drawImage(img, sx, sy, sw, sh, -sw / 2, -sh / 2, sw, sh);
        canvas.toBlob(
          (out) => finish({ blob: out ?? page.file, fileName: page.file.name }),
          'image/jpeg',
          0.92
        );
      } catch {
        finish({ blob: page.file, fileName: page.file.name });
      }
    };
    img.onerror = () => {
      window.clearTimeout(timer);
      finish({ blob: page.file, fileName: page.file.name });
    };
    img.src = page.previewUrl!;
  });
}

export function ScannerWorkspacePanel({
  selectedBatchId,
  selectedDate,
  studentOptions,
  studentSearch,
  working,
  setWorking,
  extractedRows,
  setExtractedRows,
  onBanner,
  onSaveDraft,
  onConfirmAndSend,
  onPreviewMessages,
}: ScannerWorkspacePanelProps) {
  const [pages, setPages] = useState<QueuedScanPage[]>([]);
  const [activePageIndex, setActivePageIndex] = useState(0);
  const [zoom, setZoom] = useState(1);
  const [extractionNote, setExtractionNote] = useState<string | null>(null);
  const [duplicateNotice, setDuplicateNotice] = useState<string | null>(null);
  const uploadInputRef = useRef<HTMLInputElement | null>(null);
  const cameraInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    return () => {
      pages.forEach((p) => {
        if (p.previewUrl) URL.revokeObjectURL(p.previewUrl);
      });
    };
  }, [pages]);

  const activePage = pages[activePageIndex] ?? null;

  const handleFilesSelected = async (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    const incoming: QueuedScanPage[] = [];
    for (const file of Array.from(fileList)) {
      const isPdf = file.type === 'application/pdf' || file.name.toLowerCase().endsWith('.pdf');
      const previewUrl = isPdf ? null : URL.createObjectURL(file);
      const qualityNote = await inspectImageQuality(file);
      incoming.push({
        id: `${Date.now()}-${Math.random().toString(16).slice(2, 7)}`,
        file,
        previewUrl,
        isPdf,
        rotation: 0,
        cropMarginPct: 0,
        qualityNote,
      });
    }
    setPages((prev) => {
      const next = [...prev, ...incoming];
      if (prev.length === 0) setActivePageIndex(0);
      return next;
    });
    setExtractionNote(null);
    setDuplicateNotice(null);
  };

  const handleRemovePage = (pageId: string) => {
    setPages((prev) => {
      const target = prev.find((p) => p.id === pageId);
      if (target?.previewUrl) URL.revokeObjectURL(target.previewUrl);
      const next = prev.filter((p) => p.id !== pageId);
      setActivePageIndex((idx) => Math.max(0, Math.min(idx, next.length - 1)));
      return next;
    });
  };

  const handleRotateActive = () => {
    if (!activePage || activePage.isPdf) return;
    setPages((prev) =>
      prev.map((p, idx) =>
        idx === activePageIndex ? { ...p, rotation: (p.rotation + 90) % 360 } : p
      )
    );
  };

  const handleCycleCropActive = () => {
    if (!activePage || activePage.isPdf) return;
    setPages((prev) =>
      prev.map((p, idx) => {
        if (idx !== activePageIndex) return p;
        const nextCrop: 0 | 8 | 16 =
          p.cropMarginPct === 0 ? 8 : p.cropMarginPct === 8 ? 16 : 0;
        return { ...p, cropMarginPct: nextCrop };
      })
    );
  };

  const handleExtractPages = async () => {
    if (pages.length === 0) {
      onBanner({ tone: 'absent', text: 'Upload or capture at least one study sheet page first.' });
      return;
    }
    setWorking(true);
    onBanner(null);
    setExtractionNote(null);
    setDuplicateNotice(null);
    try {
      const transformed = await Promise.all(pages.map(renderTransformedImageBlob));
      const res = await extractSessionSheetPages(transformed, selectedBatchId || undefined);
      if (res.duplicateDetected && res.duplicateNotice) {
        setDuplicateNotice(res.duplicateNotice);
      }
      setExtractionNote(
        res.warning ||
          `Extracted ${res.rows.length} student row(s) across ${res.pageCount ?? pages.length} page(s) via ${res.extractionMode}. Review highlighted items before sending.`
      );
      setExtractedRows(
        res.rows.map((r) => ({
          rowKey: `${Date.now()}-${Math.random().toString(16).slice(2, 8)}`,
          studentId: r.matchedStudentId ?? '',
          extractedStudentName: r.extractedStudentName,
          matchStatus:
            r.matchedStudentId != null
              ? 'MATCHED'
              : r.ambiguousCandidates && r.ambiguousCandidates.length > 0
                ? 'AMBIGUOUS'
                : 'UNMATCHED',
          ambiguousCandidates: r.ambiguousCandidates ?? [],
          confidenceScore: r.ocrConfidence ?? null,
          warnings: r.lowConfidence ? ['Low OCR confidence — verify student, topics, and numbers.'] : [],
          activities:
            r.activities && r.activities.length > 0
              ? r.activities
              : [
                  {
                    subject: 'General Studies',
                    topic: r.topics || 'Classwork',
                    quantity: null,
                    unit: null,
                    correctAnswers: null,
                    assignedQuantity: null,
                    pendingWork: r.sessionCovered || null,
                    homework: null,
                  },
                ],
          homework: '',
          remarks: '',
          inputMethod: 'SCANNER',
        }))
      );
    } catch (err) {
      onBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Document extraction failed.',
      });
    } finally {
      setWorking(false);
    }
  };

  const handleDownloadRegisterTemplate = async () => {
    setWorking(true);
    try {
      const { blob, filename } = await downloadDailyStudyRegisterTemplate(
        selectedBatchId || undefined,
        selectedDate
      );
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename || 'daily-study-register.pdf';
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      onBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Failed to download register PDF.',
      });
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-5">
      {/* Scanner Top Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-slate-900">
            AI Handwritten Sheet &amp; PDF Scanner
          </h2>
          <p className="text-xs text-slate-500">
            Supports multi-page JPEG, PNG, WEBP, and PDF files. Rotate/crop before scanning; always verify highlighted rows before parent dispatch.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <input
            ref={uploadInputRef}
            type="file"
            multiple
            accept="image/jpeg,image/png,image/webp,application/pdf"
            aria-label="Upload handwritten study sheets"
            onChange={(e) => void handleFilesSelected(e.target.files)}
            className="hidden"
          />
          <input
            ref={cameraInputRef}
            type="file"
            accept="image/*"
            capture="environment"
            aria-label="Capture study sheet photo"
            onChange={(e) => void handleFilesSelected(e.target.files)}
            className="hidden"
          />

          <Button
            variant="secondary"
            size="sm"
            leftIcon={<Download className="h-3.5 w-3.5" />}
            onClick={() => void handleDownloadRegisterTemplate()}
          >
            Printable Register PDF
          </Button>
          <Button
            variant="secondary"
            size="sm"
            leftIcon={<Camera className="h-3.5 w-3.5" />}
            onClick={() => cameraInputRef.current?.click()}
          >
            Camera Capture
          </Button>
          <Button
            variant="secondary"
            size="sm"
            leftIcon={<Upload className="h-3.5 w-3.5" />}
            onClick={() => uploadInputRef.current?.click()}
          >
            Upload Pages / PDF
          </Button>
          <Button
            variant="primary"
            size="sm"
            loading={working}
            disabled={pages.length === 0}
            leftIcon={<Camera className="h-3.5 w-3.5" />}
            onClick={() => void handleExtractPages()}
          >
            Scan &amp; Extract ({pages.length})
          </Button>
        </div>
      </div>

      {duplicateNotice && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 p-3 text-xs text-amber-900"
        >
          <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5 text-amber-600" />
          <div>
            <strong>Duplicate Document Warning:</strong> {duplicateNotice}
          </div>
        </div>
      )}

      {extractionNote && (
        <div className="rounded-lg border border-indigo-200 bg-indigo-50 px-3.5 py-2 text-xs text-indigo-900">
          {extractionNote}
        </div>
      )}

      {/* Side-by-Side Desktop / Stacked Mobile Split */}
      {(pages.length > 0 || extractedRows.length > 0) && (
        <div className="grid gap-5 lg:grid-cols-12 items-start">
          {/* Left Document Viewer & Rotate/Crop Controls */}
          {pages.length > 0 && activePage && (
            <div className="lg:col-span-5 rounded-xl border border-slate-200 bg-slate-50 p-3.5 space-y-3">
              {/* Page Switcher Tabs */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-1.5">
                  {pages.map((p, idx) => (
                    <button
                      key={p.id}
                      type="button"
                      onClick={() => setActivePageIndex(idx)}
                      className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-xs font-semibold ${
                        idx === activePageIndex
                          ? 'bg-indigo-600 text-white'
                          : 'bg-white border border-slate-200 text-slate-700'
                      }`}
                    >
                      Page {idx + 1}
                    </button>
                  ))}
                </div>
                <button
                  type="button"
                  aria-label="Remove active page"
                  onClick={() => handleRemovePage(activePage.id)}
                  className="text-xs text-red-600 hover:underline inline-flex items-center gap-1"
                >
                  <Trash2 className="h-3 w-3" />
                  Remove
                </button>
              </div>

              {/* Controls: Zoom / Rotate / Crop */}
              {!activePage.isPdf && (
                <div className="flex flex-wrap items-center gap-1.5 border-y border-slate-200 py-2">
                  <button
                    type="button"
                    aria-label="Zoom out"
                    onClick={() => setZoom((z) => Math.max(0.6, +(z - 0.2).toFixed(1)))}
                    className="rounded border border-slate-300 bg-white p-1.5 text-xs hover:bg-slate-100"
                  >
                    <ZoomOut className="h-3.5 w-3.5" />
                  </button>
                  <span className="font-mono text-xs px-1">{Math.round(zoom * 100)}%</span>
                  <button
                    type="button"
                    aria-label="Zoom in"
                    onClick={() => setZoom((z) => Math.min(2.2, +(z + 0.2).toFixed(1)))}
                    className="rounded border border-slate-300 bg-white p-1.5 text-xs hover:bg-slate-100"
                  >
                    <ZoomIn className="h-3.5 w-3.5" />
                  </button>
                  <button
                    type="button"
                    onClick={handleRotateActive}
                    className="ml-2 inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2.5 py-1 text-xs font-medium hover:bg-slate-100"
                  >
                    <RotateCw className="h-3.5 w-3.5" />
                    Rotate ({activePage.rotation}°)
                  </button>
                  <button
                    type="button"
                    onClick={handleCycleCropActive}
                    className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2.5 py-1 text-xs font-medium hover:bg-slate-100"
                  >
                    <Crop className="h-3.5 w-3.5" />
                    Crop {activePage.cropMarginPct > 0 ? `(${activePage.cropMarginPct}% margin)` : 'Off'}
                  </button>
                </div>
              )}

              {activePage.qualityNote && (
                <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
                  <strong>Quality check:</strong> {activePage.qualityNote}
                </div>
              )}

              <div className="overflow-auto max-h-[480px] rounded-lg border border-slate-200 bg-white flex items-center justify-center p-2">
                {activePage.isPdf ? (
                  <div className="py-12 text-center space-y-2 text-slate-600">
                    <FileText className="h-10 w-10 mx-auto text-indigo-500" />
                    <div className="text-xs font-semibold">{activePage.file.name}</div>
                    <StatusBadge tone="finalized">
                      PDF Ready ({Math.max(1, Math.round(activePage.file.size / 1024))} KB)
                    </StatusBadge>
                  </div>
                ) : activePage.previewUrl ? (
                  <img
                    src={activePage.previewUrl}
                    alt={`Scanned study sheet page ${activePageIndex + 1}`}
                    style={{
                      transform: `scale(${zoom}) rotate(${activePage.rotation}deg)`,
                      clipPath:
                        activePage.cropMarginPct > 0
                          ? `inset(${activePage.cropMarginPct}%)`
                          : undefined,
                    }}
                    className="max-h-[440px] w-full object-contain transition-transform"
                  />
                ) : null}
              </div>
            </div>
          )}

          {/* Right Extracted Student Records Review */}
          <div className={pages.length > 0 ? 'lg:col-span-7' : 'lg:col-span-12'}>
            <DailyStudyVerificationEditor
              rows={extractedRows}
              onChangeRows={setExtractedRows}
              studentOptions={studentOptions}
              studentSearch={studentSearch}
              working={working}
              emptyLabel="Click Scan & Extract after uploading sheet pages or capturing a photo."
              onSaveDraft={(rows) => onSaveDraft(rows)}
              onConfirmAndSend={(rows) => onConfirmAndSend(rows)}
              onPreviewMessages={onPreviewMessages}
            />
          </div>
        </div>
      )}
    </div>
  );
}
