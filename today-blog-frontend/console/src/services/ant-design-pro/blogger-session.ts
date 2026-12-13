export function isBloggerSession(value: unknown): value is API.CurrentUser {
  return value != null && typeof value === 'object' && 'email' in value
    && typeof value.email === 'string' && value.email.trim().length > 0;
}
