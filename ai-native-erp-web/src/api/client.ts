import type { ApiEnvelope } from '../types/api';

const BASE = '/api/v1';
const TOKEN_KEY = 'erp_auth_token';

export class ApiError extends Error {
  code: string;
  requestId?: string;

  constructor(message: string, code: string, requestId?: string) {
    super(message);
    this.name = 'ApiError';
    this.code = code;
    this.requestId = requestId;
  }
}

export function getToken(): string {
  return localStorage.getItem(TOKEN_KEY) || '';
}

export function setToken(token: string): void {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY);
}

/**
 * 统一的 401 处理：清理本地令牌并跳转登录页。
 * 供普通 API 请求与 SSE 原生 fetch 共用，避免 SSE 绕过导致令牌过期后卡死。
 */
export function handleUnauthorized(_source = 'api'): void {
  clearToken();
  const loginUrl = '/#/login';
  if (window.location.pathname.endsWith('/factory.html')) {
    if (window.location.href.indexOf(loginUrl) < 0) window.location.href = loginUrl;
  } else if (!window.location.hash.startsWith('#/login')) {
    window.location.hash = '/login';
  }
}

export async function request<T = any>(path: string, options: RequestInit = {}): Promise<ApiEnvelope<T>> {
  const token = getToken();
  const response = await fetch(`${BASE}${path}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { 'X-Auth-Token': token } : {}),
      ...(options.headers || {})
    }
  });
  let body: ApiEnvelope<T>;
  try {
    body = (await response.json()) as ApiEnvelope<T>;
  } catch {
    // 后端 500/网关错误有时返回 HTML，直接 json() 会抛出不可读错误。
    throw new ApiError(`服务返回异常（HTTP ${response.status}）`, String(response.status));
  }
  const code = String((body as any).code);
  // 认证过滤器直接返回 { code: 401 }（非统一 envelope），这里必须按 HTTP 状态和数字码一并识别，
  // 否则令牌过期后前端只报“请求失败”，不会清理令牌或跳转登录。
  if (response.status === 401 || code === '401' || code === '40101') {
    handleUnauthorized('api');
    throw new ApiError('未登录或令牌无效，请重新登录', '401');
  }
  if (body.code !== '0') {
    throw new ApiError(body.message || '请求失败', String(body.code), body.request_id);
  }
  return body;
}

export const api = {
  get<T = any>(path: string) {
    return request<T>(path, { method: 'GET' });
  },
  post<T = any>(path: string, body?: unknown) {
    return request<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) });
  },
  patch<T = any>(path: string, body?: unknown) {
    return request<T>(path, { method: 'PATCH', body: body === undefined ? undefined : JSON.stringify(body) });
  },
  put<T = any>(path: string, body?: unknown) {
    return request<T>(path, { method: 'PUT', body: body === undefined ? undefined : JSON.stringify(body) });
  },
  del<T = any>(path: string) {
    return request<T>(path, { method: 'DELETE' });
  }
};

/** 把分页参数拼成查询串。 */
export function query(params: Record<string, string | number | undefined>): string {
  const search = new URLSearchParams();
  Object.keys(params).forEach((key) => {
    const value = params[key];
    if (value !== undefined && value !== '') search.set(key, String(value));
  });
  const s = search.toString();
  return s ? `?${s}` : '';
}
