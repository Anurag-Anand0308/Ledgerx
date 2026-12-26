import { Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './context/AuthContext';
import { AppLayout } from './components/AppLayout';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';
import { CustomerDashboard } from './pages/CustomerDashboard';
import { MerchantDashboard } from './pages/MerchantDashboard';
import { AdminDashboard } from './pages/AdminDashboard';
import { ProfilePage } from './pages/ProfilePage';
import { ForgotPasswordPage } from './pages/ForgotPasswordPage';
import { TransactionsPage } from './pages/TransactionsPage';
import { LandingPage } from './pages/LandingPage';

function defaultHome(role) {
  if (role === 'MERCHANT') return '/merchant';
  if (role === 'ADMIN') return '/admin';
  return '/dashboard';
}

function ProtectedRoute({ allowedRoles, children }) {
  const { user, bootstrapping } = useAuth();
  if (bootstrapping) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-slate-50 text-sm text-slate-500">
        Restoring secure session...
      </div>
    );
  }
  if (!user) {
    return <Navigate to="/login" replace />;
  }
  if (allowedRoles && !allowedRoles.includes(user.role)) {
    return <Navigate to={defaultHome(user.role)} replace />;
  }
  return <AppLayout>{children}</AppLayout>;
}

export default function App() {
  const { user, bootstrapping } = useAuth();

  return (
    <Routes>
      <Route path="/" element={<LandingPage />} />
      <Route
        path="/login"
        element={!bootstrapping && user ? <Navigate to={defaultHome(user.role)} replace /> : <LoginPage />}
      />
      <Route
        path="/register"
        element={!bootstrapping && user ? <Navigate to={defaultHome(user.role)} replace /> : <RegisterPage />}
      />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route
        path="/dashboard"
        element={
          <ProtectedRoute allowedRoles={['CUSTOMER']}>
            <CustomerDashboard />
          </ProtectedRoute>
        }
      />
      <Route
        path="/merchant"
        element={
          <ProtectedRoute allowedRoles={['MERCHANT']}>
            <MerchantDashboard />
          </ProtectedRoute>
        }
      />
      <Route
        path="/admin"
        element={
          <ProtectedRoute allowedRoles={['ADMIN']}>
            <AdminDashboard />
          </ProtectedRoute>
        }
      />
      <Route
        path="/transactions"
        element={
          <ProtectedRoute allowedRoles={['CUSTOMER', 'MERCHANT']}>
            <TransactionsPage />
          </ProtectedRoute>
        }
      />
      <Route
        path="/profile"
        element={
          <ProtectedRoute allowedRoles={['CUSTOMER', 'MERCHANT', 'ADMIN']}>
            <ProfilePage />
          </ProtectedRoute>
        }
      />
      <Route
        path="*"
        element={<Navigate to={user ? defaultHome(user.role) : '/'} replace />}
      />
    </Routes>
  );
}
