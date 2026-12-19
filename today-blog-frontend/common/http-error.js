const statusMessages = {
  400: 'badRequest',
  401: 'signInAndTryAgain',
  403: 'accessDenied',
  404: 'resourceNotFound',
  429: 'tooManyRequests',
  500: 'internalServerError',
};

function text(value) {
  return typeof value === 'string' && value.trim() ? value : undefined;
}

function fieldErrors(items) {
  if (!Array.isArray(items)) {
    return [];
  }
  return items.flatMap(item => {
    const detail = text(item?.detail) ?? text(item?.message) ?? text(item);
    return detail ? [{ field: text(item?.field), code: text(item?.code), detail }] : [];
  });
}

function legacyFieldErrors(validation) {
  if (!validation || typeof validation !== 'object' || Array.isArray(validation)) {
    return fieldErrors(validation);
  }
  return fieldErrors(Object.entries(validation).map(([field, value]) => ({
    field,
    detail: value,
  })));
}

export function describeHttpError(error, translate) {
  const response = error?.response;
  const status = Number.isInteger(response?.status) ? response.status : -1;
  const data = response?.data;
  const code = text(data?.code);
  const title = text(data?.title);
  const detail = text(data?.detail);
  const canceled = error?.code === 'ERR_CANCELED' || error?.__CANCEL__ === true;
  const errors = fieldErrors(data?.errors);
  const validation = errors.length ? errors : legacyFieldErrors(data?.validation);
  const timedOut = !response && (error?.code === 'ECONNABORTED' || error?.code === 'ETIMEDOUT');
  let fallback = 'couldNotReachTheServer';
  if (response) {
    fallback = statusMessages[status] ?? 'theServiceIsUnavailable';
  }
  else if (timedOut) {
    fallback = 'theRequestTimedOut';
  }
  const message = validation[0]?.detail ?? detail ?? text(data?.message) ?? title
    ?? (timedOut ? text(error?.config?.timeoutErrorMessage) : undefined)
    ?? translate(fallback);

  return { status, code, title, detail, canceled, validation, message };
}

// Preserve the Axios error for existing callers that use response, code or isAxiosError.
export function normalizeHttpError(error, translate) {
  const problem = describeHttpError(error, translate);
  if (!problem.canceled && error && typeof error === 'object') {
    error.status = problem.status;
    error.message = problem.message;
  }
  return problem;
}
