import { ChevronLeft, ChevronRight } from 'lucide-react';
import { Button } from './Button';

export function Pagination({
  page,
  totalPages,
  totalElements,
  hasNext,
  hasPrevious,
  onPageChange,
}: {
  page: number;
  totalPages?: number;
  totalElements?: number;
  hasNext: boolean;
  hasPrevious: boolean;
  onPageChange: (nextPage: number) => void;
}) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 pt-3 border-t border-[#E2E8F0] text-xs text-[#64748B]">
      <div>
        Page <strong className="text-[#0F172A]">{page + 1}</strong>
        {typeof totalPages === 'number' && totalPages > 0 ? ` of ${totalPages}` : ''}
        {typeof totalElements === 'number' ? ` • ${totalElements} total` : ''}
      </div>
      <div className="flex items-center gap-2">
        <Button
          variant="secondary"
          size="sm"
          disabled={!hasPrevious}
          onClick={() => onPageChange(Math.max(0, page - 1))}
          leftIcon={<ChevronLeft className="h-3.5 w-3.5" aria-hidden="true" />}
        >
          Previous
        </Button>
        <Button
          variant="secondary"
          size="sm"
          disabled={!hasNext}
          onClick={() => onPageChange(page + 1)}
          rightIcon={<ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />}
        >
          Next
        </Button>
      </div>
    </div>
  );
}
