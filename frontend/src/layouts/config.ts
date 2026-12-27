import { LayoutModeEnum } from "@@/constants/app-key"
import { getLayoutsConfig } from "@@/utils/local-storage"

/** 系统布局配置类型 */
export interface LayoutsConfig {
  showSettings: boolean
  layoutMode: LayoutModeEnum
  showTagsView: boolean
  showLogo: boolean
  fixedHeader: boolean
  showFooter: boolean
  showNotify: boolean
  showThemeSwitch: boolean
  showScreenfull: boolean
  showSearchMenu: boolean
  cacheTagsView: boolean
  showWatermark: boolean
  showGreyMode: boolean
  showColorWeakness: boolean
}

const DEFAULT_CONFIG: LayoutsConfig = {
  showSettings: true,
  layoutMode: LayoutModeEnum.Left,
  showTagsView: false,
  fixedHeader: true,
  showFooter: false,
  showLogo: true,
  showNotify: false,
  showThemeSwitch: true,
  showScreenfull: true,
  showSearchMenu: true,
  cacheTagsView: false,
  showWatermark: false,
  showGreyMode: false,
  showColorWeakness: false
}

/** 合并默认布局配置与本地用户偏好 */
export const layoutsConfig: LayoutsConfig = {
  ...DEFAULT_CONFIG,
  ...getLayoutsConfig(),
  showSettings: DEFAULT_CONFIG.showSettings
}
