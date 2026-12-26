import axios from 'axios';

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 12000
});

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('vf_jwt_token');
  config.sessionToken = token;
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

http.interceptors.response.use(
  (resp) => {
    if (resp.config.sessionToken !== localStorage.getItem('vf_jwt_token')) {
      return Promise.reject({ code: 'SESSION_CHANGED', message: '账号已切换' });
    }
    return resp.data;
  },
  (error) => {
    if (axios.isCancel(error)) return Promise.reject(error);
    const payload = error.response?.data && typeof error.response.data === 'object' ? error.response.data : {
      code: 'NETWORK_ERROR',
      message: error.message || '网络连接异常，请检查后端 Spring Boot 服务是否已启动'
    };
    payload.httpStatus = error?.response?.status || 500;
    if (payload.httpStatus === 403 && payload.code === 'FACE_VERIFICATION_REQUIRED') {
      window.dispatchEvent(new CustomEvent('vf:face-verification-required', { detail: payload }));
    }
    return Promise.reject(payload);
  }
);

export default http;
