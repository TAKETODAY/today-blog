export const APP_INIT = '@@INIT'
export const UPDATE_SETTINGS = 'update-settings'
export const UPDATE_NAVIGATION = 'update-navigation'
export const UPDATE_USER_SESSION = 'update-user-session'
export const UPDATE_CATEGORIES = 'update-categories'
export const UPDATE_LABELS = 'update-labels'
export const UPDATE_POPULAR = 'update-popular'

export const UPDATE_WINDOW_RESIZE = 'update-window-resize'
export const UPDATE_HTTP_ERROR_MESSAGE = 'updateHttpErrorMessage'
export const CLEAR_HTTP_ERROR_MESSAGE = 'clearHttpErrorMessage'

export function navigationsMapStateToProps(state) {
  return { navigations: state.navigation }
}

export function userSessionMapStateToProps(state) {
  return { userSession: state.user.session }
}

export function navigationsUserSessionMapStateToProps(state) {
  return { navigations: state.navigation, userSession: state.user.session }
}

export function settingsMapStateToProps(state) {
  return { settings: state.settings }
}

export function userSessionSettingsMapStateToProps(state) {
  return { userSession: state.user.session, settings: state.settings }
}

export function navigationsUserSessionSettingsMapStateToProps(state) {
  return { navigations: state.navigation, userSession: state.user.session, settings: state.settings }
}


