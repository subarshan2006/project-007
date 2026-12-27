import { useRef, useState } from 'react';
import { Camera, UploadCloud } from 'lucide-react';

export function FileDropzone({
  accept = 'image/jpeg,image/png,image/webp,application/pdf',
  multiple = false,
  maxSizeMb = 10,
  captureCamera = false,
  label = 'Upload files or drag and drop',
  hint = 'PNG, JPG, WEBP or PDF up to 10MB',
  onFilesSelected,
  onError,
}: {
  accept?: string;
  multiple?: boolean;
  maxSizeMb?: number;
  captureCamera?: boolean;
  label?: string;
  hint?: string;
  onFilesSelected: (files: File[]) => void;
  onError?: (message: string) => void;
}) {
  const inputRef = useRef<HTMLInputElement>(null);
  const cameraRef = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);

  const validateAndEmit = (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    const files = Array.from(fileList);
    const maxBytes = maxSizeMb * 1024 * 1024;
    const oversized = files.find((f) => f.size > maxBytes);
    if (oversized) {
      onError?.(`"${oversized.name}" exceeds the ${maxSizeMb}MB limit.`);
      return;
    }
    onFilesSelected(files);
  };

  return (
    <div
      onDragOver={(e) => {
        e.preventDefault();
        setDragging(true);
      }}
      onDragLeave={() => setDragging(false)}
      onDrop={(e) => {
        e.preventDefault();
        setDragging(false);
        validateAndEmit(e.dataTransfer.files);
      }}
      className={`rounded-xl border-2 border-dashed p-5 text-center transition-colors ${
        dragging
          ? 'border-[#4F46E5] bg-[#EEF2FF]'
          : 'border-[#CBD5E1] bg-[#F8FAFC] hover:border-[#94A3B8]'
      }`}
    >
      <input
        ref={inputRef}
        type="file"
        accept={accept}
        multiple={multiple}
        className="hidden"
        onChange={(e) => {
          validateAndEmit(e.target.files);
          e.target.value = '';
        }}
      />
      {captureCamera && (
        <input
          ref={cameraRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="hidden"
          onChange={(e) => {
            validateAndEmit(e.target.files);
            e.target.value = '';
          }}
        />
      )}

      <UploadCloud className="mx-auto h-7 w-7 text-[#4F46E5]" aria-hidden="true" />
      <p className="mt-2 text-sm font-semibold text-[#0F172A]">{label}</p>
      <p className="mt-0.5 text-xs text-[#64748B]">{hint}</p>
      <div className="mt-3 flex flex-wrap justify-center gap-2">
        <button
          type="button"
          onClick={() => inputRef.current?.click()}
          className="rounded-lg border border-[#E2E8F0] bg-white px-3 py-1.5 text-xs font-semibold text-[#0F172A] hover:bg-[#F1F5F9]"
        >
          Browse Files
        </button>
        {captureCamera && (
          <button
            type="button"
            onClick={() => cameraRef.current?.click()}
            className="inline-flex items-center gap-1.5 rounded-lg bg-[#4F46E5] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[#4338CA]"
          >
            <Camera className="h-3.5 w-3.5" aria-hidden="true" />
            Take Photo
          </button>
        )}
      </div>
    </div>
  );
}
