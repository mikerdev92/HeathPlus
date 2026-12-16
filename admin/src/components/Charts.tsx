"use client";

import { Empty } from "antd";
import { useState } from "react";

/**
 * Small dependency-free SVG charts for the dashboard. Bars: one or more series side by side per label;
 * Line: one series. Both scale to their container's width and show the value under the pointer.
 */
type Series = { name: string; color: string; values: number[] };

const H = 220;
const PAD = { top: 12, right: 12, bottom: 28, left: 48 };

function niceMax(v: number): number {
  if (v <= 0) return 1;
  const p = 10 ** Math.floor(Math.log10(v));
  return Math.ceil(v / p) * p;
}

function format(v: number): string {
  if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(1)}M`;
  if (v >= 10_000) return `${(v / 1000).toFixed(0)}k`;
  if (v >= 1000) return `${(v / 1000).toFixed(1)}k`;
  return String(Math.round(v * 100) / 100);
}

function Axes({ max, width, labels }: { max: number; width: number; labels: string[] }) {
  const ticks = [0, 0.25, 0.5, 0.75, 1];
  const plotH = H - PAD.top - PAD.bottom;
  const step = Math.max(1, Math.ceil(labels.length / Math.max(1, Math.floor((width - PAD.left) / 48))));
  const slot = (width - PAD.left - PAD.right) / Math.max(labels.length, 1);
  return (
    <g fontSize={11} fill="var(--hp-text-3)">
      {ticks.map((f) => {
        const y = PAD.top + plotH * (1 - f);
        return (
          <g key={f}>
            <line x1={PAD.left} x2={width - PAD.right} y1={y} y2={y} stroke="var(--hp-grid)" />
            <text x={PAD.left - 6} y={y + 4} textAnchor="end">
              {format(max * f)}
            </text>
          </g>
        );
      })}
      {labels.map((l, i) =>
        i % step === 0 ? (
          <text key={i} x={PAD.left + slot * (i + 0.5)} y={H - 8} textAnchor="middle">
            {l}
          </text>
        ) : null,
      )}
    </g>
  );
}

export function BarChart({ labels, series, width = 640 }: { labels: string[]; series: Series[]; width?: number }) {
  const [hover, setHover] = useState<number | null>(null);
  if (!labels.length) return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />;
  const max = niceMax(Math.max(...series.flatMap((s) => s.values), 0));
  const plotH = H - PAD.top - PAD.bottom;
  const slot = (width - PAD.left - PAD.right) / labels.length;
  const barW = Math.max(2, (slot * 0.7) / series.length);
  return (
    <div>
      <svg viewBox={`0 0 ${width} ${H}`} width="100%" role="img" onMouseLeave={() => setHover(null)}>
        <Axes max={max} width={width} labels={labels} />
        {labels.map((_, i) => (
          <g key={i} onMouseEnter={() => setHover(i)}>
            <rect x={PAD.left + slot * i} y={PAD.top} width={slot} height={plotH} fill={hover === i ? "var(--hp-hover)" : "transparent"} />
            {series.map((s, j) => {
              const h = (s.values[i] / max) * plotH;
              return (
                <rect
                  key={s.name}
                  x={PAD.left + slot * i + slot * 0.15 + barW * j}
                  y={PAD.top + plotH - h}
                  width={barW - 1}
                  height={h}
                  fill={s.color}
                  rx={2}
                />
              );
            })}
          </g>
        ))}
      </svg>
      <Legend series={series} hover={hover} labels={labels} />
    </div>
  );
}

export function LineChart({ labels, series, width = 640 }: { labels: string[]; series: Series; width?: number }) {
  const [hover, setHover] = useState<number | null>(null);
  if (!labels.length) return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />;
  const max = niceMax(Math.max(...series.values, 0));
  const plotH = H - PAD.top - PAD.bottom;
  const slot = (width - PAD.left - PAD.right) / labels.length;
  const pts = series.values.map((v, i) => [PAD.left + slot * (i + 0.5), PAD.top + plotH - (v / max) * plotH] as const);
  const path = pts.map(([x, y], i) => `${i ? "L" : "M"}${x},${y}`).join(" ");
  const area = `${path} L${pts[pts.length - 1][0]},${PAD.top + plotH} L${pts[0][0]},${PAD.top + plotH} Z`;
  return (
    <div>
      <svg viewBox={`0 0 ${width} ${H}`} width="100%" role="img" onMouseLeave={() => setHover(null)}>
        <Axes max={max} width={width} labels={labels} />
        <path d={area} fill={series.color} opacity={0.12} />
        <path d={path} fill="none" stroke={series.color} strokeWidth={2} />
        {pts.map(([x, y], i) => (
          <g key={i} onMouseEnter={() => setHover(i)}>
            <rect x={PAD.left + slot * i} y={PAD.top} width={slot} height={plotH} fill="transparent" />
            {hover === i && <circle cx={x} cy={y} r={4} fill={series.color} />}
          </g>
        ))}
      </svg>
      <Legend series={[series]} hover={hover} labels={labels} />
    </div>
  );
}

function Legend({ series, hover, labels }: { series: Series[]; hover: number | null; labels: string[] }) {
  return (
    <div style={{ display: "flex", flexWrap: "wrap", gap: 16, fontSize: 12, color: "var(--hp-text-2)", minHeight: 20 }}>
      {hover !== null && <strong>{labels[hover]}</strong>}
      {series.map((s) => (
        <span key={s.name}>
          <span style={{ display: "inline-block", width: 10, height: 10, background: s.color, borderRadius: 2, marginRight: 6 }} />
          {s.name}
          {hover !== null && `: ${format(s.values[hover] ?? 0)}`}
        </span>
      ))}
    </div>
  );
}
