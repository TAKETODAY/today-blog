/*
 * Original Author -> Harry Yang (taketoday@foxmail.com) https://taketoday.cn
 * Copyright © TODAY & 2017 - 2023 All Rights Reserved.
 *
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS HEADER
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see [http://www.gnu.org/licenses/]
 */

import { message, Modal, notification } from 'antd';
import React from 'react';
import { describeHttpError, normalizeHttpError } from '../../../common/http-error';
import { getPath, goToLogin, isNotLoginPage } from './common';
import { siteText as t } from './site-i18n';

const translateHttpError = key => t(key === 'signInAndTryAgain' ? 'errors.sessionExpired' : `errors.${key}`);
const presentedErrors = new WeakSet();

let loginDialogOpened = false;

const hideLoginDialogPaths = ['/not-found', '/user/login'];

export function showLoginDialog(loginCallback, onCancel, problem = undefined) {
  if (loginDialogOpened) {
    return true;
  }
  const path = getPath();
  if (path === '/') {
    goToLogin();
    return true;
  }
  if (hideLoginDialogPaths.includes(path)) {
    return false;
  }

  loginDialogOpened = true;
  Modal.confirm({
    title: problem?.title ?? t('errors.signInRequired'),
    content: <span style={{ color: 'red' }}>{problem?.detail ?? t('errors.youAreSignedOutOr')}<br/>
      <strong>{t('errors.ifYouHaveUnsavedChanges')}</strong>
    </span>,
    cancelText: t('errors.cancel'),
    okText: t('errors.signIn'),
    onOk: () => {
      loginDialogOpened = false;
      const isNotLogin = isNotLoginPage();
      if (isNotLogin) {
        goToLogin();
      }
      loginCallback?.(!isNotLogin);
    },
    onCancel: () => {
      loginDialogOpened = false;
      onCancel?.();
    },
  });
  return true;
}

function problemPresentation(problem, fallbackTitle) {
  return {
    message: problem.title ?? fallbackTitle,
    description: problem.detail ?? (problem.message !== problem.title ? problem.message : undefined),
  };
}

export function getLocalHttpErrorPresentation(error, fallback = translateHttpError('theServiceIsUnavailable')) {
  if (presentedErrors.has(error)) {
    return undefined;
  }
  const problem = describeHttpError(error, translateHttpError);
  if (problem.canceled) {
    return undefined;
  }
  if (problem.title || problem.detail) {
    return problemPresentation(problem, fallback);
  }
  return {
    message: error?.isAxiosError || error?.response ? problem.message : fallback,
    description: undefined,
  };
}

export function handleHttpError(error) {
  const problem = normalizeHttpError(error, translateHttpError);
  if (problem.canceled || presentedErrors.has(error)) {
    return;
  }
  const sessionRequired = problem.status === 401 && (!problem.code || problem.code === 'auth.required');
  if (sessionRequired && showLoginDialog(undefined, undefined, problem)) {
    presentedErrors.add(error);
    return;
  }
  if (error?.config?.errorPresentation === 'local') {
    return;
  }
  if (error && typeof error === 'object') {
    presentedErrors.add(error);
  }
  notification.warn(problemPresentation(problem, t('errors.notice')));
}

export function showHttpErrorMessage(error, fallback) {
  const presentation = getLocalHttpErrorPresentation(error, fallback);
  if (!presentation) {
    return;
  }
  if (error && typeof error === 'object') {
    presentedErrors.add(error);
  }
  if (presentation.description) {
    notification.error(presentation);
  }
  else {
    message.error(presentation.message);
  }
}
