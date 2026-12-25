import axios from 'axios';

// Access token lives STRICTLY in memory (never localStorage) to mitigate XSS (ADR-006).
let inMemoryAccessToken = null;
let onUnauthorizedHandler = null;
let refreshPromise = null;

export function setAccessToken(token) {
  inMemoryAccessToken = token || null;
}

export function getAccessToken() {
  return inMemoryAccessToken;
}

export function setOnUnauthorized(handler) {
  onUnauthorizedHandler = handler;
}

export function newIdempotencyKey() {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID();
  }
  return `ldx-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`;
}

export function extractApiError(error) {
  const data = error?.response?.data;
  if (data && typeof data === 'object') {
    if (data.fieldErrors && Object.keys(data.fieldErrors).length > 0) {
      const details = Object.entries(data.fieldErrors)
        .map(([k, v]) => `${k}: ${v}`)
        .join(', ');
      return data.detail ? `${data.detail} (${details})` : details;
    }
    if (data.detail) {
      return data.detail;
    }
    if (data.title) {
      return data.title;
    }
  }
  return error?.message || 'An unexpected error occurred.';
}

export function refreshAccessToken() {
  // Single-flight refresh: prevents concurrent 401s (or StrictMode double-mounts)
  // from triggering backend refresh-token reuse detection!
  if (!refreshPromise) {
    refreshPromise = api
      .post('/auth/refresh')
      .then((res) => {
        setAccessToken(res.data.accessToken);
        return res.data;
      })
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

export const api = axios.create({
  baseURL: '/api/v1',
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json',
  },
});

api.interceptors.request.use((config) => {
  if (inMemoryAccessToken) {
    config.headers.Authorization = `Bearer ${inMemoryAccessToken}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config;
    const status = error.response?.status;
    const url = originalRequest?.url || '';

    const isAuthEndpoint =
      url.includes('/auth/login') ||
      url.includes('/auth/register') ||
      url.includes('/auth/refresh') ||
      url.includes('/auth/logout');

    if (status === 401 && !originalRequest?._retry && !isAuthEndpoint) {
      originalRequest._retry = true;
      try {
        const data = await refreshAccessToken();
        originalRequest.headers.Authorization = `Bearer ${data.accessToken}`;
        return api(originalRequest);
      } catch (refreshError) {
        setAccessToken(null);
        if (onUnauthorizedHandler) {
          onUnauthorizedHandler();
        }
        return Promise.reject(refreshError);
      }
    }

    return Promise.reject(error);
  }
);
