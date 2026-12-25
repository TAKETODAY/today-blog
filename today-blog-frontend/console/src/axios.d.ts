import 'axios';

declare module 'axios' {
  interface AxiosRequestConfig {
    // Show ordinary request errors in the calling page; session expiry is still handled globally.
    errorPresentation?: 'local';
  }
}
