import { useId } from 'react';
import { Calendar } from 'lucide-react';

export function DatePicker({
  label,
  value,
  onChange,
  min,
  max,
  error,
  required,
  disabled,
  id,
}: {
  label?: string;
  value: string;
  onChange: (value: string) => void;
  min?: string;
  max?: string;
  error?: string;
  required?: boolean;
  disabled?: boolean;
  id?: string;
}) {
  const generatedId = useId();
  const inputId = id ?? generatedId;

  return (
    <div className="space-y-1">
      {label && (
        <label htmlFor={inputId} className="block text-xs font-semibold text-[#0F172A]">
          {label}
          {required && <span className="text-[#DC2626] ml-0.5">*</span>}
        </label>
      )}
      <div className="relative">
        <Calendar
          className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-[#64748B]"
          aria-hidden="true"
        />
        <input
          id={inputId}
          type="date"
          value={value}
          min={min}
          max={max}
          required={required}
          disabled={disabled}
          onChange={(e) => onChange(e.target.value)}
          className={`w-full min-h-[40px] rounded-lg border bg-white pl-9 pr-3 py-2 text-sm font-mono text-[#0F172A] transition-colors focus:outline-none focus:ring-2 ${
            error
              ? 'border-[#DC2626] focus:border-[#DC2626] focus:ring-[#DC2626]/20'
              : 'border-[#E2E8F0] hover:border-[#CBD5E1] focus:border-[#4F46E5] focus:ring-[#4F46E5]/20'
          }`}
        />
      </div>
      {error && (
        <p role="alert" className="text-xs font-medium text-[#DC2626]">
          {error}
        </p>
      )}
    </div>
  );
}
