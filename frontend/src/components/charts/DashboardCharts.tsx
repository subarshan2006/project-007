import { Card, CardContent, CardHeader, CardTitle, EmptyState } from '../ui';

export interface BarDatum {
  label: string;
  primary: number;
  secondary?: number;
}

export function BarChartCard({
  title,
  subtitle,
  data,
  primaryLabel,
  secondaryLabel,
  primaryColor = '#4F46E5',
  secondaryColor = '#CBD5E1',
  valueFormatter = (v) => String(v),
}: {
  title: string;
  subtitle?: string;
  data: BarDatum[];
  primaryLabel: string;
  secondaryLabel?: string;
  primaryColor?: string;
  secondaryColor?: string;
  valueFormatter?: (value: number) => string;
}) {
  const maxVal = Math.max(
    1,
    ...data.map((d) => Math.max(d.primary, d.secondary ?? 0))
  );
  const hasValues = data.some((d) => d.primary > 0 || (d.secondary ?? 0) > 0);

  return (
    <Card>
      <CardHeader className="py-3.5">
        <div>
          <CardTitle className="text-sm">{title}</CardTitle>
          {subtitle && <p className="text-[11px] text-[#64748B]">{subtitle}</p>}
        </div>
        <div className="flex items-center gap-3 text-[11px] text-[#64748B]">
          <span className="inline-flex items-center gap-1.5">
            <span className="h-2.5 w-2.5 rounded-xs" style={{ backgroundColor: primaryColor }} />
            {primaryLabel}
          </span>
          {secondaryLabel && (
            <span className="inline-flex items-center gap-1.5">
              <span className="h-2.5 w-2.5 rounded-xs" style={{ backgroundColor: secondaryColor }} />
              {secondaryLabel}
            </span>
          )}
        </div>
      </CardHeader>
      <CardContent className="pt-4">
        {data.length === 0 || !hasValues ? (
          <EmptyState
            title="No records yet"
            description="Chart values will populate automatically from live database records."
          />
        ) : (
          <div className="space-y-3" role="img" aria-label={title}>
            <div className="flex items-end gap-2 h-36 pt-3 border-b border-[#E2E8F0]">
              {data.map((d) => {
                const primaryPct = Math.max(4, Math.round((d.primary / maxVal) * 100));
                const secondaryPct =
                  typeof d.secondary === 'number'
                    ? Math.max(d.secondary > 0 ? 4 : 0, Math.round((d.secondary / maxVal) * 100))
                    : 0;
                return (
                  <div
                    key={d.label}
                    className="flex-1 flex flex-col items-center justify-end h-full min-w-0 gap-1"
                  >
                    <div className="w-full flex items-end justify-center gap-1 h-full">
                      {typeof d.secondary === 'number' && (
                        <div
                          title={`${secondaryLabel ?? 'Series 2'}: ${valueFormatter(d.secondary)}`}
                          className="w-3 sm:w-3.5 rounded-t transition-all"
                          style={{ height: `${secondaryPct}%`, backgroundColor: secondaryColor }}
                        />
                      )}
                      <div
                        title={`${primaryLabel}: ${valueFormatter(d.primary)}`}
                        className="w-3 sm:w-3.5 rounded-t transition-all"
                        style={{ height: `${primaryPct}%`, backgroundColor: primaryColor }}
                      />
                    </div>
                  </div>
                );
              })}
            </div>
            <div className="flex items-center justify-between gap-2">
              {data.map((d) => (
                <div key={d.label} className="flex-1 text-center min-w-0">
                  <div className="text-[10px] font-medium text-[#64748B] truncate" title={d.label}>
                    {d.label}
                  </div>
                  <div className="text-[10px] font-semibold text-[#0F172A] truncate">
                    {valueFormatter(d.primary)}
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

export function TrendLineChartCard({
  title,
  subtitle,
  data,
  strokeColor = '#4F46E5',
  valueSuffix = '',
}: {
  title: string;
  subtitle?: string;
  data: Array<{ label: string; value: number }>;
  strokeColor?: string;
  valueSuffix?: string;
}) {
  const maxVal = Math.max(1, ...data.map((d) => d.value));
  const hasValues = data.some((d) => d.value > 0);
  const width = 320;
  const height = 110;
  const padX = 16;
  const padY = 14;

  const points = data.map((d, idx) => {
    const x =
      data.length <= 1
        ? width / 2
        : padX + (idx * (width - padX * 2)) / (data.length - 1);
    const y =
      height - padY - ((d.value / maxVal) * (height - padY * 2));
    return { x, y, ...d };
  });

  const polylinePoints = points.map((p) => `${p.x},${p.y}`).join(' ');

  return (
    <Card>
      <CardHeader className="py-3.5">
        <div>
          <CardTitle className="text-sm">{title}</CardTitle>
          {subtitle && <p className="text-[11px] text-[#64748B]">{subtitle}</p>}
        </div>
      </CardHeader>
      <CardContent className="pt-4">
        {data.length === 0 || !hasValues ? (
          <EmptyState
            title="No trend data yet"
            description="Trend points will appear once records are logged."
          />
        ) : (
          <div className="space-y-2">
            <svg
              viewBox={`0 0 ${width} ${height}`}
              className="w-full h-32 overflow-visible"
              role="img"
              aria-label={title}
            >
              <line
                x1={padX}
                y1={height - padY}
                x2={width - padX}
                y2={height - padY}
                stroke="#E2E8F0"
                strokeWidth="1"
              />
              {points.length > 1 && (
                <polyline
                  fill="none"
                  stroke={strokeColor}
                  strokeWidth="2.5"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  points={polylinePoints}
                />
              )}
              {points.map((p) => (
                <g key={p.label}>
                  <circle cx={p.x} cy={p.y} r="3.5" fill="#FFFFFF" stroke={strokeColor} strokeWidth="2" />
                  <title>{`${p.label}: ${p.value}${valueSuffix}`}</title>
                </g>
              ))}
            </svg>
            <div className="flex items-center justify-between gap-2">
              {points.map((p) => (
                <div key={p.label} className="flex-1 text-center min-w-0">
                  <div className="text-[10px] font-medium text-[#64748B] truncate">{p.label}</div>
                  <div className="text-[10px] font-semibold text-[#0F172A]">
                    {p.value}
                    {valueSuffix}
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
