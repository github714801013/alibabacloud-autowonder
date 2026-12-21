import { describe, expect, it } from 'vitest';
import { ApiError, ErrorCodes } from '@/shared/types/common';
import { isNotFoundError } from './errors';

describe('isNotFoundError', () => {
  it('matches a missing workitem reported through the ApiError code', () => {
    expect(isNotFoundError(new ApiError(ErrorCodes.WORKITEM_NOT_FOUND, '工单不存在', null))).toBe(true);
    expect(isNotFoundError(new ApiError(ErrorCodes.NOT_FOUND, '资源不存在', null))).toBe(true);
  });

  it('keeps polling for other failures', () => {
    expect(isNotFoundError(new ApiError(ErrorCodes.CONFLICT, '冲突', null))).toBe(false);
    expect(isNotFoundError(new ApiError('10000', '网络错误', null))).toBe(false);
    expect(isNotFoundError(new Error('404'))).toBe(false);
    expect(isNotFoundError(null)).toBe(false);
  });
});
