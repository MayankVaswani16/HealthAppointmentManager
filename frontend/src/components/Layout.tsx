import { CalendarCheck, CalendarDays, LogOut, Stethoscope, Users } from "lucide-react";
import clsx from "clsx";
import { NavLink, Outlet, useNavigate } from "react-router-dom";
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

export function Layout() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const items = user ? NAV[user.role] : [];

  async function handleLogout() {
    await logout();
    navigate("/login", { replace: true });
  }

  return (
    <div className="flex min-h-full flex-col">
      <header className="border-b border-ink-200 bg-white">
        <div className="mx-auto flex max-w-6xl items-center gap-6 px-4 py-3">
          <div className="flex items-center gap-2">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-brand-500">
              <Stethoscope className="h-4 w-4 text-white" />
            </div>
            <span className="text-sm font-semibold text-ink-900">City Clinic</span>
          </div>

          <nav className="flex flex-1 items-center gap-1">
            {items.map(({ to, label, icon: Icon }) => (
              <NavLink
                key={to}
                to={to}
                className={({ isActive }) =>
                  clsx(
                    "inline-flex items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium transition-colors",
                    isActive ? "bg-brand-50 text-brand-700" : "text-ink-600 hover:bg-ink-100",
                  )
                }
              >
                <Icon className="h-4 w-4" />
                {label}
              </NavLink>
            ))}
          </nav>

          {user && (
            <div className="flex items-center gap-3">
              <div className="text-right">
                <p className="text-sm font-medium text-ink-800">{user.fullName ?? user.email}</p>
                <p className="text-xs text-ink-500">{user.role.toLowerCase()}</p>
              </div>
              <button
                onClick={handleLogout}
                className="rounded-lg p-2 text-ink-500 hover:bg-ink-100 hover:text-ink-700"
                title="Sign out"
              >
                <LogOut className="h-4 w-4" />
              </button>
            </div>
          )}
        </div>
      </header>

      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6">
        <Outlet />
      </main>
    </div>
  );
}
