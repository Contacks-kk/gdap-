const SYSTEM_NAME = "labor-contract-chain"

/** 本地持久化与会话级缓存键名集合 */
export class CacheKey {
  static readonly TOKEN = `${SYSTEM_NAME}-token-key`
  static readonly CURRENT_ORG_ID = `${SYSTEM_NAME}-current-org-id-key`
  static readonly WORKSPACE_MODE = `${SYSTEM_NAME}-workspace-mode-key`
  static readonly API_BASE_URL = `${SYSTEM_NAME}-api-base-url`
  static readonly CONFIG_LAYOUT = `${SYSTEM_NAME}-config-layout-key`
  static readonly SIDEBAR_STATUS = `${SYSTEM_NAME}-sidebar-status-key`
  static readonly ACTIVE_THEME_NAME = `${SYSTEM_NAME}-active-theme-name-key`
  static readonly VISITED_VIEWS = `${SYSTEM_NAME}-visited-views-key`
  static readonly CACHED_VIEWS = `${SYSTEM_NAME}-cached-views-key`
}
