import {
  CalendarCheck,
  CalendarDays,
  LogOut,
  Plus,
  Stethoscope,
  Users,
} from "lucide-react";
import clsx from "clsx";
import { Link, NavLink, Outlet, useNavigate } from "react-router-dom";
import { useAuth } from "../lib/auth";
import type { Role } from "../lib/api";

interface NavItem {
  to: string;
  label: string;
  icon: typeof CalendarDays;
}

/** Navigation is derived from role, so nobody is shown a door that will not open. */
const NAV: Record<Role, NavItem[]> = {
  PATIENT: [
    { to: "/doctors", label: "Find a doctor", icon: Stethoscope },
    { to: "/appointments", label: "My appointments", icon: CalendarDays },
    { to: "/calendar", label: "Calendar sync", icon: CalendarCheck },
  ],
  DOCTOR: [
    { to: "/doctor/schedule", label: "My schedule", icon: CalendarDays },
    { to: "/calendar", label: "Calendar sync", icon: CalendarCheck },
  ],
  ADMIN: [
    { to: "/admin/doctors", label: "Doctors", icon: Users },
    { to: "/admin/operations", label: "Operations", icon: CalendarDays },
  ],
};

/** The primary action per role, pinned to the bottom of the sidebar. */
const PRIMARY_ACTION: Record<Role, { to: string; label: string } | null> = {
  PATIENT: { to: "/doctors", label: "Book new" },
  DOCTOR: null,
  ADMIN: { to: "/admin/doctors", label: "Add doctor" },
};

function navClass({ isActive }: { isActive: boolean }) {
  return clsx(
    "flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm transition-colors",
    isActive
      ? "border-r-2 border-brand-500 bg-ink-200/50 font-semibold text-brand-600"
      : "text-ink-600 hover:bg-ink-100 hover:text-brand-600",
  );
}

export function Layout() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const items = user ? NAV[user.role] : [];
  const action = user ? PRIMARY_ACTION[user.role] : null;

  async function handleLogout() {
    await logout();
    navigate("/login", { replace: true });
  }

  return (
    <div className="min-h-full">
      {/* The same ambient field the public pages use, so the product reads as
          one continuous surface either side of signing in. */}
      <div aria-hidden className="gradient-field" />
      <div aria-hidden className="gradient-grid" />

      {/* Sidebar. Hidden below md, where the bottom bar takes over. */}
      <nav className="fixed left-0 top-0 z-40 hidden h-screen w-64 flex-col border-r border-ink-200 bg-surface/70 px-4 py-8 backdrop-blur-xl md:flex">
        <div className="mb-8 flex items-center gap-3 px-2">
          <div className="flex h-9 w-9 items-center justify-center rounded-full bg-brand-500 text-on-brand">
            <Stethoscope className="h-4.5 w-4.5" strokeWidth={2.5} />
          </div>
          <div>
            <p className="text-lg font-bold leading-none tracking-tight text-brand-600">
              City Clinic
            </p>
            <p className="mt-1 text-[11px] uppercase tracking-[0.16em] text-ink-500">
              Clinical Precision
            </p>
          </div>
        </div>

        <ul className="flex flex-1 flex-col gap-1">
          {items.map(({ to, label, icon: Icon }) => (
            <li key={to}>
              <NavLink to={to} className={navClass} end={to === "/doctors"}>
                <Icon className="h-4 w-4" />
                {label}
              </NavLink>
            </li>
          ))}
        </ul>

        {action && (
          <Link
            to={action.to}
            className="mt-auto inline-flex items-center justify-center gap-2 rounded-lg bg-brand-500 px-4 py-2.5 text-xs font-semibold uppercase tracking-wide text-on-brand shadow-[0_0_20px_rgba(20,184,166,0.15)] transition-colors hover:bg-brand-600"
          >
            <Plus className="h-4 w-4" />
            {action.label}
          </Link>
        )}
      </nav>

      {/* Top bar. Translucent so content scrolling beneath stays legible. */}
      <header className="fixed left-0 right-0 top-0 z-30 flex h-16 items-center gap-4 border-b border-ink-200 bg-surface/80 px-5 backdrop-blur-md md:left-64">
        <div className="flex items-center gap-2 md:hidden">
          <Stethoscope className="h-5 w-5 text-brand-500" />
          <span className="font-bold tracking-tight text-brand-600">City Clinic</span>
        </div>

        {user && (
          <div className="ml-auto flex items-center gap-3">
            <div className="text-right">
              <p className="text-sm font-medium text-ink-900">{user.fullName ?? user.email}</p>
              <p className="text-[11px] uppercase tracking-wider text-ink-500">
                {user.role.toLowerCase()}
              </p>
            </div>
            <div className="flex h-9 w-9 items-center justify-center rounded-full border border-ink-200 bg-ink-100 text-sm font-semibold text-brand-600">
              {(user.fullName ?? user.email).charAt(0).toUpperCase()}
            </div>
            <button
              onClick={handleLogout}
              className="rounded-lg p-2 text-ink-500 transition-colors hover:bg-ink-100 hover:text-brand-600"
              title="Sign out"
            >
              <LogOut className="h-4 w-4" />
            </button>
          </div>
        )}
      </header>

      <main className="relative z-10 min-h-screen pb-24 pt-16 md:pb-8 md:pl-64">
        <div className="mx-auto w-full max-w-[1440px] px-4 py-6 md:px-6">
          <Outlet />
        </div>
      </main>

      {/* Mobile navigation. The sidebar is hidden below md, so the same
          role-derived items appear here rather than being unreachable. */}
      <nav className="fixed bottom-0 left-0 right-0 z-40 flex border-t border-ink-200 bg-surface/80 backdrop-blur-xl md:hidden">
        {items.map(({ to, label, icon: Icon }) => (
          <NavLink
            key={to}
            to={to}
            end={to === "/doctors"}
            className={({ isActive }) =>
              clsx(
                "flex flex-1 flex-col items-center gap-1 py-3 text-[11px] transition-colors",
                isActive ? "text-brand-600" : "text-ink-500",
              )
            }
          >
            <Icon className="h-5 w-5" />
            {label.split(" ")[0]}
          </NavLink>
        ))}
      </nav>
    </div>
  );
}
