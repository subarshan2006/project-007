import React from 'react';
import { EmptyState } from './EmptyState';

export interface DataTableColumn<T> {
  key: string;
  header: string;
  align?: 'left' | 'right' | 'center';
  render: (row: T) => React.ReactNode;
  mobileHide?: boolean;
}

export function DataTable<T>({
  columns,
  data,
  rowKey,
  emptyTitle = 'No records found',
  emptyDescription,
  onRowClick,
}: {
  columns: DataTableColumn<T>[];
  data: T[];
  rowKey: (row: T) => string;
  emptyTitle?: string;
  emptyDescription?: string;
  onRowClick?: (row: T) => void;
}) {
  if (data.length === 0) {
    return <EmptyState title={emptyTitle} description={emptyDescription} />;
  }

  return (
    <div className="rounded-xl border border-[#E2E8F0] bg-white overflow-hidden">
      {/* Desktop Table */}
      <div className="hidden md:block overflow-x-auto">
        <table className="min-w-full text-sm">
          <thead className="bg-[#F8FAFC] border-b border-[#E2E8F0] text-left text-xs font-semibold uppercase tracking-wide text-[#64748B]">
            <tr>
              {columns.map((col) => (
                <th
                  key={col.key}
                  className={`px-4 py-3 ${
                    col.align === 'right'
                      ? 'text-right'
                      : col.align === 'center'
                        ? 'text-center'
                        : 'text-left'
                  }`}
                >
                  {col.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-[#E2E8F0]">
            {data.map((row) => (
              <tr
                key={rowKey(row)}
                onClick={onRowClick ? () => onRowClick(row) : undefined}
                className={
                  onRowClick ? 'hover:bg-[#F8FAFC] cursor-pointer transition-colors' : 'hover:bg-[#F8FAFC]/60'
                }
              >
                {columns.map((col) => (
                  <td
                    key={col.key}
                    className={`px-4 py-3 text-[#0F172A] ${
                      col.align === 'right'
                        ? 'text-right'
                        : col.align === 'center'
                          ? 'text-center'
                          : 'text-left'
                    }`}
                  >
                    {col.render(row)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* Mobile Card List (Zero Horizontal Overflow) */}
      <div className="md:hidden divide-y divide-[#E2E8F0]">
        {data.map((row) => (
          <div
            key={rowKey(row)}
            onClick={onRowClick ? () => onRowClick(row) : undefined}
            className={`p-4 space-y-2 ${onRowClick ? 'active:bg-[#F8FAFC] cursor-pointer' : ''}`}
          >
            {columns
              .filter((c) => !c.mobileHide)
              .map((col) => (
                <div key={col.key} className="flex items-start justify-between gap-3 text-xs">
                  <span className="font-semibold text-[#64748B] shrink-0">{col.header}</span>
                  <div className="text-right text-[#0F172A] min-w-0">{col.render(row)}</div>
                </div>
              ))}
          </div>
        ))}
      </div>
    </div>
  );
}
