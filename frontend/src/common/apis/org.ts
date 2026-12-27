import type {
  DepartmentItem,
  MemberStatus,
  OrganizationItem,
  OrgMemberItem,
  PermissionItem,
  RoleItem
} from "@@/types/domain"
import { request } from "@/http/axios"

export interface CreateOrganizationPayload {
  orgName?: string
  companyName?: string
  unifiedSocialCreditCode: string
  legalRepresentative: string
  contactPhone?: string
  contactEmail?: string
  address?: string
}

export interface SaveDepartmentPayload {
  parentId?: number | null
  deptName: string
  deptCode: string
  leaderName?: string
  sortOrder?: number
  status?: number
}

export interface CreateMemberPayload {
  username?: string
  password?: string
  realName?: string
  userId?: number
  employeeNo?: string
  deptId?: number | null
  phone?: string
  email?: string
  roleIds?: number[]
}

export interface CreateRolePayload {
  roleCode: string
  roleName: string
  description?: string
  permissionIds?: number[]
}

/** 创建新组织主体（创建人自动成为 ORG_OWNER） */
export function createOrganizationApi(data: CreateOrganizationPayload) {
  return request<ApiResponseData<OrganizationItem>>({
    url: "/org/organizations",
    method: "post",
    skipOrgHeader: true,
    data: {
      orgName: data.orgName || data.companyName,
      companyName: data.companyName || data.orgName,
      unifiedSocialCreditCode: data.unifiedSocialCreditCode,
      legalRepresentative: data.legalRepresentative,
      contactPhone: data.contactPhone,
      contactEmail: data.contactEmail,
      address: data.address
    }
  })
}

/** 查询当前组织部门列表 */
export function getDepartmentListApi(params?: { keyword?: string }) {
  return request<ApiResponseData<DepartmentItem[]>>({
    url: "/org/departments",
    method: "get",
    params,
    silentError: true
  })
}

/** 在当前组织下创建部门 */
export function createDepartmentApi(data: SaveDepartmentPayload) {
  return request<ApiResponseData<DepartmentItem>>({
    url: "/org/departments",
    method: "post",
    data
  })
}

/** 更新当前组织下的部门信息 */
export function updateDepartmentApi(id: number | string, data: SaveDepartmentPayload) {
  return request<ApiResponseData<DepartmentItem>>({
    url: `/org/departments/${id}`,
    method: "put",
    data
  })
}

/** 查询当前组织成员列表 */
export function getMembersApi(params?: { status?: MemberStatus | ""; memberStatus?: MemberStatus | ""; deptId?: number; keyword?: string }) {
  return request<ApiResponseData<OrgMemberItem[]>>({
    url: "/org/members",
    method: "get",
    params: {
      memberStatus: params?.memberStatus || params?.status || undefined,
      deptId: params?.deptId,
      keyword: params?.keyword
    },
    silentError: true
  })
}

/** 新增或关联用户至当前组织成员 */
export function createMemberApi(data: CreateMemberPayload) {
  return request<ApiResponseData<OrgMemberItem>>({
    url: "/org/members",
    method: "post",
    data
  })
}

/** 变更组织成员状态（ACTIVE / LEFT / SUSPENDED） */
export function updateMemberStatusApi(memberId: number | string, status: MemberStatus) {
  return request<ApiResponseData<OrgMemberItem>>({
    url: `/org/members/${memberId}/status`,
    method: "put",
    data: {
      memberStatus: status
    }
  })
}

/** 上传并更新当前组织 Logo 图片 */
export function uploadOrgLogoApi(file: File) {
  const formData = new FormData()
  formData.append("file", file)
  return request<ApiResponseData<{ logoObjectKey: string; logoUrl: string }>>({
    url: "/org/logo",
    method: "post",
    data: formData
  })
}

/** 更新组织成员多角色绑定 */
export function updateMemberRolesApi(memberId: number | string, roleIds: number[]) {
  return request<ApiResponseData<OrgMemberItem>>({
    url: `/org/members/${memberId}/roles`,
    method: "put",
    data: {
      roleIds
    }
  })
}

/** 查询平台全部可分配 RBAC 权限点字典 */
export function getPermissionsApi() {
  return request<ApiResponseData<PermissionItem[]>>({
    url: "/org/permissions",
    method: "get",
    silentError: true
  })
}

/** 查询当前组织角色列表 */
export function getRolesApi() {
  return request<ApiResponseData<RoleItem[]>>({
    url: "/org/roles",
    method: "get",
    silentError: true
  })
}

/** 创建当前组织自定义角色 */
export function createRoleApi(data: CreateRolePayload) {
  return request<ApiResponseData<RoleItem>>({
    url: "/org/roles",
    method: "post",
    data
  })
}

/** 更新指定角色拥有的权限集合 */
export function updateRolePermissionsApi(roleId: number | string, permissionIds: number[]) {
  return request<ApiResponseData<RoleItem>>({
    url: `/org/roles/${roleId}/permissions`,
    method: "put",
    data: {
      permissionIds
    }
  })
}
