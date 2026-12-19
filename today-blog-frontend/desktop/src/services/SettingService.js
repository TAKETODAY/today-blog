import { http, getCacheable } from 'core';

export default class SettingService {

  settings = {
    'site.icp': '',
    'site.copyright': 'Copyright © TODAY & 2017 - 2023 All Rights Reserved.',
    'site.otherFooter': ''
  }

  getSettingsMap() {
    return getCacheable("/api/settings").then(res => {
      this.settings = res.data
    })
  }

  getSettings() {
    return http.get(`/api/settings`)
  }

}
