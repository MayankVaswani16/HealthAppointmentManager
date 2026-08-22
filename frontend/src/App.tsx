import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import { AuthProvider, RequireRole, useAuth, homeFor } from "./lib/auth";
import { Layout } from "./components/Layout";
import { AuthPage } from "./routes/AuthPage";
import { DoctorSearch } from "./routes/patient/DoctorSearch";
import { BookAppointment } from "./routes/patient/BookAppointment";
import { MyAppointments } from "./routes/patient/MyAppointments";
import { VisitSummary } from "./routes/patient/VisitSummary";
import { DoctorSchedule } from "./routes/doctor/Schedule";
import { DoctorAppointmentDetail } from "./routes/doctor/AppointmentDetail";
import { AdminDoctors } from "./routes/admin/AdminDoctors";
import { AdminOperations } from "./routes/admin/AdminOperations";
import { CalendarSettings } from "./routes/CalendarSettings";
import { Landing } from "./routes/Landing";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // Availability changes underneath the user constantly, so treating cached
      // data as fresh would show slots that are already gone.
      staleTime: 10_000,
      retry: (failureCount, error) => {
        // Never retry an authorisation failure - it will not succeed on the
        // second attempt, and retrying just delays the redirect to login.
        const status = (error as { response?: { status?: number } })?.response?.status;
        if (status === 401 || status === 403 || status === 404) return false;
        return failureCount < 2;
      },
    },
  },
});

/** Sends an already-signed-in user to the landing page for their role. */
function RoleHome() {
  const { user } = useAuth();
  return <Navigate to={user ? homeFor(user.role) : "/"} replace />;
}

/**
 * The public front door.
 *
 * A visitor with no session sees the marketing page; anyone already signed in is
 * sent straight to their portal, because showing a signed-in clinician a "Doctor
 * login" card would be nonsense.
 */
function Home() {
  const { user } = useAuth();
  if (user) return <Navigate to={homeFor(user.role)} replace />;
  return <Landing />;
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <AuthProvider>
          <Routes>
            <Route path="/" element={<Home />} />
            <Route path="/login" element={<AuthPage />} />

            <Route element={<Layout />}>

              {/* Patient */}
              <Route
                path="/doctors"
                element={
                  <RequireRole roles={["PATIENT", "ADMIN"]}>
                    <DoctorSearch />
                  </RequireRole>
                }
              />
              <Route
                path="/doctors/:doctorId/book"
                element={
                  <RequireRole roles={["PATIENT"]}>
                    <BookAppointment />
                  </RequireRole>
                }
              />
              <Route
                path="/appointments"
                element={
                  <RequireRole roles={["PATIENT"]}>
                    <MyAppointments />
                  </RequireRole>
                }
              />
              <Route
                path="/appointments/:appointmentId/summary"
                element={
                  <RequireRole roles={["PATIENT"]}>
                    <VisitSummary />
                  </RequireRole>
                }
              />

              {/* Calendar - patients and doctors both link their own */}
              <Route
                path="/calendar"
                element={
                  <RequireRole roles={["PATIENT", "DOCTOR"]}>
                    <CalendarSettings />
                  </RequireRole>
                }
              />

              {/* Doctor */}
              <Route
                path="/doctor/schedule"
                element={
                  <RequireRole roles={["DOCTOR"]}>
                    <DoctorSchedule />
                  </RequireRole>
                }
              />
              <Route
                path="/doctor/appointments/:appointmentId"
                element={
                  <RequireRole roles={["DOCTOR"]}>
                    <DoctorAppointmentDetail />
                  </RequireRole>
                }
              />

              {/* Admin */}
              <Route
                path="/admin/doctors"
                element={
                  <RequireRole roles={["ADMIN"]}>
                    <AdminDoctors />
                  </RequireRole>
                }
              />
              <Route
                path="/admin/operations"
                element={
                  <RequireRole roles={["ADMIN"]}>
                    <AdminOperations />
                  </RequireRole>
                }
              />
            </Route>

            <Route path="*" element={<RoleHome />} />
          </Routes>
        </AuthProvider>
      </BrowserRouter>
    </QueryClientProvider>
  );
}
