import clsx from "clsx";
import { AlertCircle, CheckCircle2, Info, Loader2, TriangleAlert, X } from "lucide-react";
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes } from "react";

/**
 * A small hand-rolled component set.
 *
 * Deliberately not a component library: this app needs about eight primitives,
 * and eight readable ones beat a dependency whose theming has to be fought.
 */

// ---------------------------------------------------------------- Button

type ButtonVariant = "primary" | "secondary" | "ghost" | "danger";

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  loading?: boolean;
  icon?: ReactNode;
}

const BUTTON_STYLES: Record<ButtonVariant, string> = {
  primary:
    "bg-brand-500 text-on-brand font-semibold hover:bg-brand-600 disabled:bg-brand-300 "
    + "disabled:text-ink-100 shadow-[0_0_20px_rgba(20,184,166,0.15)]",
  secondary:
    "bg-ink-100 text-ink-800 border border-ink-200 hover:border-brand-500 hover:text-brand-600 "
    + "disabled:text-ink-400 disabled:hover:border-ink-200",
  ghost: "text-ink-600 hover:bg-ink-100 hover:text-brand-600 disabled:text-ink-400",
  danger: "bg-red-500/90 text-white hover:bg-red-500 disabled:bg-red-900 disabled:text-ink-500",
};

export function Button({
  variant = "primary",
  loading = false,
  icon,
  className,
  children,
  disabled,
  ...rest
}: ButtonProps) {
  return (
    <button
      {...rest}
      // A loading button must also be disabled, or a double-click submits twice.
      disabled={disabled || loading}
      className={clsx(
        "inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-medium",
        "transition-colors disabled:cursor-not-allowed",
        BUTTON_STYLES[variant],
        className,
      )}
    >
      {loading ? <Loader2 className="h-4 w-4 animate-spin" /> : icon}
      {children}
    </button>
  );
}

// ---------------------------------------------------------------- Fields

interface FieldProps {
  label: string;
  hint?: string;
  error?: string;
  required?: boolean;
  children: ReactNode;
}

export function Field({ label, hint, error, required, children }: FieldProps) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-sm font-medium text-ink-700">
        {label}
        {required && <span className="ml-0.5 text-red-400">*</span>}
      </span>
      {children}
      {hint && !error && <span className="mt-1 block text-xs text-ink-500">{hint}</span>}
      {error && <span className="mt-1 block text-xs text-red-400">{error}</span>}
    </label>
  );
}

const CONTROL =
  "w-full rounded-lg border border-ink-200 bg-ink-100 px-3 py-2 text-sm text-ink-900 " +
  "placeholder:text-ink-400 focus:border-brand-500 focus:outline-none focus:ring-1 focus:ring-brand-500 " +
  "focus:shadow-[0_0_20px_rgba(20,184,166,0.15)] transition-shadow " +
  "disabled:bg-ink-50 disabled:text-ink-500";

export function Input({ className, ...rest }: InputHTMLAttributes<HTMLInputElement>) {
  return <input {...rest} className={clsx(CONTROL, className)} />;
}

export function Textarea({ className, ...rest }: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return <textarea {...rest} className={clsx(CONTROL, "min-h-24 resize-y", className)} />;
}

export function Select({ className, children, ...rest }: SelectHTMLAttributes<HTMLSelectElement>) {
  return (
    <select {...rest} className={clsx(CONTROL, className)}>
      {children}
    </select>
  );
}

// ---------------------------------------------------------------- Surfaces

export function Card({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <div className={clsx("rounded-xl border border-ink-200 bg-surface", className)}>{children}</div>
  );
}

export function CardHeader({ title, subtitle, action }: { title: string; subtitle?: string; action?: ReactNode }) {
  return (
    <div className="flex items-start justify-between gap-4 border-b border-ink-200 px-5 py-4">
      <div>
        <h2 className="text-base font-semibold text-ink-900">{title}</h2>
        {subtitle && <p className="mt-0.5 text-sm text-ink-500">{subtitle}</p>}
      </div>
      {action}
    </div>
  );
}

// ---------------------------------------------------------------- Feedback

type AlertTone = "info" | "success" | "warning" | "error";

const ALERT_STYLES: Record<AlertTone, { box: string; Icon: typeof Info }> = {
  info: { box: "bg-brand-50 text-brand-800 border-brand-200", Icon: Info },
  success: { box: "bg-emerald-500/10 text-emerald-300 border-emerald-500/25", Icon: CheckCircle2 },
  warning: { box: "bg-amber-500/10 text-amber-200 border-amber-500/25", Icon: TriangleAlert },
  error: { box: "bg-red-500/10 text-red-300 border-red-500/25", Icon: AlertCircle },
};

export function Alert({ tone = "info", title, children }: { tone?: AlertTone; title?: string; children?: ReactNode }) {
  const { box, Icon } = ALERT_STYLES[tone];
  return (
    <div className={clsx("flex gap-3 rounded-lg border px-4 py-3 text-sm", box)}>
      <Icon className="mt-0.5 h-4 w-4 shrink-0" />
      <div>
        {title && <p className="font-medium">{title}</p>}
        {children && <div className={clsx(title && "mt-0.5")}>{children}</div>}
      </div>
    </div>
  );
}

/**
 * Urgency badge.
 *
 * `null` renders as "Not assessed" rather than defaulting to low. That mirrors
 * the backend decision: an unassessed patient shown as low urgency is worse
 * than one shown as unassessed.
 */
export function UrgencyBadge({ level }: { level: "LOW" | "MEDIUM" | "HIGH" | null | undefined }) {
  if (!level) {
    return (
      <span className="inline-flex items-center rounded-full border border-ink-300 bg-ink-100 px-2.5 py-0.5 text-xs font-medium text-ink-600">
        Not assessed
      </span>
    );
  }
  const styles = {
    LOW: "bg-emerald-500/12 text-emerald-300 border-emerald-500/25",
    MEDIUM: "bg-amber-500/12 text-amber-200 border-amber-500/25",
    HIGH: "bg-red-500/15 text-red-300 border-red-500/30",
  }[level];
  return (
    <span className={clsx("inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-semibold", styles)}>
      {level}
    </span>
  );
}

export function StatusBadge({ status }: { status: string }) {
  const styles: Record<string, string> = {
    HELD: "bg-amber-500/12 text-amber-200 border-amber-500/25",
    CONFIRMED: "bg-brand-100 text-brand-800 border-brand-200",
    COMPLETED: "bg-emerald-500/12 text-emerald-300 border-emerald-500/25",
    CANCELLED: "bg-ink-100 text-ink-500 border-ink-200",
    NO_SHOW: "bg-red-500/12 text-red-300 border-red-500/25",
  };
  return (
    <span
      className={clsx(
        "inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium",
        styles[status] ?? "bg-ink-100 text-ink-600 border-ink-300",
      )}
    >
      {status.replace("_", " ").toLowerCase()}
    </span>
  );
}

export function Spinner({ label }: { label?: string }) {
  return (
    <div className="flex items-center justify-center gap-2 py-10 text-sm text-ink-500">
      <Loader2 className="h-4 w-4 animate-spin" />
      {label ?? "Loading"}
    </div>
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="px-5 py-12 text-center">
      <p className="text-sm font-medium text-ink-700">{title}</p>
      {children && <div className="mt-1 text-sm text-ink-500">{children}</div>}
    </div>
  );
}

// ---------------------------------------------------------------- Modal

export function Modal({
  open,
  title,
  onClose,
  children,
  footer,
}: {
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
}) {
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4 backdrop-blur-sm">
      <div className="glass-panel w-full max-w-lg rounded-xl shadow-2xl shadow-black/50">
        <div className="flex items-center justify-between border-b border-ink-200 px-5 py-4">
          <h2 className="text-base font-semibold text-ink-900">{title}</h2>
          <button onClick={onClose} className="rounded p-1 text-ink-500 hover:bg-ink-100" aria-label="Close">
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="px-5 py-4">{children}</div>
        {footer && <div className="flex justify-end gap-2 border-t border-ink-200 px-5 py-3">{footer}</div>}
      </div>
    </div>
  );
}
