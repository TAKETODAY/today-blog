import { http } from "@/utils";
import { isBloggerSession } from './blogger-session';

/** 获取当前用户，204 表示未登录。 */
export async function currentUser() {
  return http.get<unknown>('/api/auth').then(response => ({
    ...response,
    data: response.status === 200 && isBloggerSession(response.data) ? response.data : undefined,
  }))
}

/** 此处后端没有提供注释 GET /api/notices */
export async function getNotices() {
  return http.get('/api/notices')
}
