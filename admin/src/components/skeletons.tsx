"use client";

import { Table, type TableProps } from "antd";
import "./skeletons.css";

const KEYFRAMES = `@keyframes hp-shimmer{0%{background-position:100% 0}100%{background-position:-100% 0}}`;

function ensureKeyframes() {
  if (typeof document === "undefined" || document.getElementById("hp-skel-kf")) return;
  const el = document.createElement("style");
  el.id = "hp-skel-kf";
  el.textContent = KEYFRAMES;
  document.head.appendChild(el);
}

type BoxProps = {
  width?: number | string;
  height?: number | string;
  radius?: number;
  circle?: boolean;
  style?: React.CSSProperties;
  className?: string;
};

/** Single shimmer block. Hidden from assistive tech; parent sets aria-busy. */
export function SkelBox({ width = "100%", height = 14, radius = 8, circle, style, className }: BoxProps) {
  ensureKeyframes();
  return (
    <span
      aria-hidden
      className={`hp-skel${className ? ` ${className}` : ""}`}
      style={{
        width: circle ? height : width,
        height,
        borderRadius: circle ? 999 : radius,
        display: "block",
        backgroundImage: "linear-gradient(90deg, var(--hp-skel-base, #e6ebf2) 0%, var(--hp-skel-shine, #f7f9fc) 45%, var(--hp-skel-base, #e6ebf2) 90%)",
        backgroundSize: "200% 100%",
        backgroundColor: "var(--hp-skel-base, #e6ebf2)",
        animation: "hp-shimmer 1.4s ease-in-out infinite",
        pointerEvents: "none",
        ...style,
      }}
    />
  );
}

export function SkelText({ lines = 3, last = "60%" }: { lines?: number; last?: string }) {
  return (
    <div className="hp-skel-stack" aria-hidden>
      {Array.from({ length: lines }, (_, i) => (
        <SkelBox key={i} height={12} width={i === lines - 1 ? last : "100%"} />
      ))}
    </div>
  );
}

export function SkelAvatar({ size = 40 }: { size?: number }) {
  return <SkelBox height={size} circle />;
}

export function SkelCard({ children, height }: { children?: React.ReactNode; height?: number }) {
  return (
    <div className="hp-skel-card" style={{ minHeight: height }} aria-busy aria-hidden>
      {children ?? <SkelText lines={4} />}
    </div>
  );
}

export function SkelChart({ height = 220 }: { height?: number }) {
  return (
    <div className="hp-skel-card" aria-busy aria-hidden>
      <SkelBox width={160} height={16} />
      <div style={{ height: 12 }} />
      <SkelBox height={height} radius={10} />
      <div className="hp-skel-row" style={{ marginTop: 12 }}>
        <SkelBox height={40} />
        <SkelBox height={40} />
        <SkelBox height={40} />
      </div>
    </div>
  );
}

export function SkelForm({ fields = 6 }: { fields?: number }) {
  return (
    <div className="hp-skel-stack" aria-busy aria-hidden>
      {Array.from({ length: fields }, (_, i) => (
        <div key={i}>
          <SkelBox width={96} height={12} />
          <div style={{ height: 8 }} />
          <SkelBox height={36} radius={8} />
        </div>
      ))}
    </div>
  );
}

export function SkelList({ rows = 6, avatar = true }: { rows?: number; avatar?: boolean }) {
  return (
    <div aria-busy aria-hidden>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="hp-skel-list-row">
          {avatar && <SkelAvatar size={40} />}
          <div style={{ flex: 1 }}>
            <SkelBox width="70%" height={14} />
            <div style={{ height: 8 }} />
            <SkelBox width="40%" height={12} />
          </div>
        </div>
      ))}
    </div>
  );
}

export function SkelTable({ rows = 8, cols = 5 }: { rows?: number; cols?: number }) {
  return (
    <div className="hp-skel-table" aria-busy="true" aria-hidden>
      <div className="hp-skel-table-head hp-skel-row">
        {Array.from({ length: cols }, (_, i) => (
          <SkelBox key={i} height={12} />
        ))}
      </div>
      {Array.from({ length: rows }, (_, r) => (
        <div key={r} className="hp-skel-row hp-skel-table-row">
          {Array.from({ length: cols }, (_, c) => (
            <SkelBox key={c} height={14} width={c === 0 ? "70%" : "85%"} />
          ))}
        </div>
      ))}
    </div>
  );
}

export function SkelDashboard() {
  return (
    <div className="hp-skel-stack" aria-busy="true">
      <div className="hp-skel-row hp-skel-stats">
        {Array.from({ length: 4 }, (_, i) => (
          <div key={i} className="hp-skel-card">
            <SkelBox width="45%" height={12} />
            <div style={{ height: 12 }} />
            <SkelBox width="60%" height={28} />
            <div style={{ height: 8 }} />
            <SkelBox width="30%" height={12} />
          </div>
        ))}
      </div>
      <div className="hp-skel-row hp-skel-charts">
        <SkelChart />
        <SkelChart />
      </div>
      <div className="hp-skel-card">
        <SkelBox width={180} height={16} />
        <div style={{ height: 16 }} />
        <SkelTable rows={5} cols={4} />
      </div>
    </div>
  );
}

export function SkelLayout() {
  return (
    <div className="hp-skel-layout" aria-busy="true" aria-live="polite">
      <aside className="hp-skel-sider">
        <SkelBox width={120} height={28} />
        <div style={{ height: 24 }} />
        {Array.from({ length: 10 }, (_, i) => (
          <SkelBox key={i} height={18} style={{ marginBottom: 14 }} />
        ))}
      </aside>
      <div className="hp-skel-main">
        <div className="hp-skel-top">
          <SkelBox width={220} height={22} style={{ marginLeft: "auto" }} />
        </div>
        <div className="hp-skel-body">
          <SkelDashboard />
        </div>
      </div>
    </div>
  );
}

/**
 * Ant Design table with a matching skeleton on the first load. Reloads keep the current rows
 * (useRemote already preserves data) instead of flashing a spinner overlay.
 */
export function HpTable<T extends object>(props: TableProps<T>) {
  const src = props.dataSource;
  const empty = src == null || (Array.isArray(src) && src.length === 0);
  if (props.loading && empty) {
    const cols = Array.isArray(props.columns) ? Math.min(Math.max(props.columns.length, 3), 7) : 5;
    return <SkelTable rows={8} cols={cols} />;
  }
  return <Table<T> {...props} loading={false} />;
}
