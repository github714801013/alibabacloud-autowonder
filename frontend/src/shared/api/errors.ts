import { ApiError, ErrorCodes } from '@/shared/types/common';

/** 轮询型查询用：资源已不可访问（工单不存在/404）时没有再试的意义，应立即停止刷新。 */
export function isNotFoundError(error: unknown): boolean {
  return error instanceof ApiError
    && (error.code === ErrorCodes.NOT_FOUND || error.code === ErrorCodes.WORKITEM_NOT_FOUND);
}
